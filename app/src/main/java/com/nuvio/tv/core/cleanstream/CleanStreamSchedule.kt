package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Entry
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Kind
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * NuvioTv-Clean: the Schedule's data (see CleanStreamScheduleRules). The followed titles
 * are the shows and films in the open profile's library plus the shows it watched in
 * the last four months; their dates come from TMDB (the next and last episode of a
 * show, the release dates of a film), in the profile's language. Answers are kept for
 * 12 hours. Reminders are kept per profile on the TV.
 */
@Singleton
class CleanStreamSchedule @Inject constructor(
    @ApplicationContext private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val watchProgressRepository: WatchProgressRepository,
    private val tmdbService: TmdbService,
    private val profileManager: ProfileManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    /** The followed titles with their dates, in timeline order. */
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _loadedFor = MutableStateFlow(-1)
    /** The profile whose Schedule has finished loading (Home's "Coming up" waits for it). */
    val loadedFor: StateFlow<Int> = _loadedFor.asStateFlow()
    private val _reminders = MutableStateFlow<Set<String>>(emptySet())
    /** Ids with a reminder on, for the open profile. */
    val reminders: StateFlow<Set<String>> = _reminders.asStateFlow()

    private val prefs by lazy { context.getSharedPreferences("clean_schedule", Context.MODE_PRIVATE) }
    private val cache = ConcurrentHashMap<String, Pair<Long, Entry?>>()
    private var refreshJob: Job? = null
    private var lastRefresh = 0L
    private var lastProfile = -1

    private val profileId: Int get() = profileManager.activeProfileId.value

    /** Load (or reload when older than 30 minutes, the profile changed, or [force]). */
    fun refresh(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val profile = profileId
        if (profile != lastProfile) {
            _reminders.value = prefs.getStringSet("reminders_$profile", emptySet()).orEmpty().toSet()
            _dismissed.value = prefs.getStringSet("dismissed_$profile", emptySet()).orEmpty().toSet()
            _available.value = loadAvailable(profile)
            _entries.value = emptyList()
        }
        if (!force && profile == lastProfile && now - lastRefresh < 30 * 60_000L && _entries.value.isNotEmpty()) return
        if (refreshJob?.isActive == true && profile == lastProfile) return
        lastProfile = profile
        lastRefresh = now
        refreshJob?.cancel()
        refreshJob = scope.launch {
            _loading.value = true
            try {
                _entries.value = load()
                _loadedFor.value = profile
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Schedule failed: ${e.message}")
                _loadedFor.value = profile
            } finally {
                _loading.value = false
            }
        }
    }

    // ---- reminders --------------------------------------------------------

    fun toggleReminder(id: String): Boolean {
        val now = _reminders.value.toMutableSet()
        val on = if (id in now) { now.remove(id); false } else { now.add(id); true }
        // A film reminder turned off forgets its stream check; turned on, the film stays listed
        // after its date until an add-on has it, so its Schedule entry is loaded again
        if (!on) {
            prefs.edit().remove(filmKey(profileId, id)).apply()
            _available.value = _available.value - id
        }
        _reminders.value = now
        prefs.edit().putStringSet("reminders_$profileId", now).apply()
        return on
    }

    /** True once the open profile's Schedule has loaded (the reminders window waits for it). */
    fun loadedForActive(): Boolean = _loadedFor.value == profileId

    private val _dismissed = MutableStateFlow<Set<String>>(emptySet())
    /** Items of the reminders window the viewer closed (title and date), for the open profile. */
    val dismissed: StateFlow<Set<String>> = _dismissed.asStateFlow()

    /** The reminders window: reminders whose day has come, new episodes, films an add-on now has. */
    fun notices(today: LocalDate = LocalDate.now()): List<CleanStreamScheduleRules.Notice> =
        CleanStreamScheduleRules.notices(_entries.value, _reminders.value, _dismissed.value, today, _available.value)

    // ---- film reminders by a real stream (see CleanStreamFilmWatch) ---------

    private val _available = MutableStateFlow<Map<String, CleanStreamScheduleRules.Found>>(emptyMap())
    /** Reminded films one of the add-ons has a stream for (4K, or HD after 14 days), open profile. */
    val available: StateFlow<Map<String, CleanStreamScheduleRules.Found>> = _available.asStateFlow()

    private fun filmKey(profile: Int, id: String) = "film_${profile}_$id"

    private fun loadAvailable(profile: Int): Map<String, CleanStreamScheduleRules.Found> {
        val ids = prefs.getStringSet("reminders_$profile", emptySet()).orEmpty()
        return ids.mapNotNull { id -> filmState(profile, id).first.found?.let { id to it } }.toMap()
    }

    /** A reminded film's check and when it was last asked (0 = never). */
    fun filmState(profile: Int, id: String): Pair<CleanStreamScheduleRules.FilmCheck, Long> {
        val parts = prefs.getString(filmKey(profile, id), null)?.split(';').orEmpty()
        val since = parts.getOrNull(0)?.toLongOrNull()
        val found = parts.getOrNull(1)?.let { f -> CleanStreamScheduleRules.Found.entries.firstOrNull { it.name == f } }
        val checked = parts.getOrNull(2)?.toLongOrNull() ?: 0L
        return CleanStreamScheduleRules.FilmCheck(since, found) to checked
    }

    fun saveFilmState(profile: Int, id: String, check: CleanStreamScheduleRules.FilmCheck, checkedAt: Long) {
        prefs.edit().putString(filmKey(profile, id), "${check.hdSince ?: ""};${check.found?.name ?: ""};$checkedAt").apply()
        if (profile == profileId && check.found != null) _available.value = _available.value + (id to check.found)
    }

    /** The open profile's reminded films, as the Schedule lists them. */
    fun remindedFilms(): List<Entry> = _entries.value.filter { it.type == "movie" && it.id in _reminders.value }

    /**
     * The viewer opened (or closed) a film the add-ons have: its reminder is done (as in
     * nuvio-native-legacy, the reminder is removed once the film is opened).
     */
    fun finishFilmReminder(id: String) {
        val profile = profileId
        if (id in _reminders.value) toggleReminder(id)
        prefs.edit().remove(filmKey(profile, id)).apply()
        _available.value = _available.value - id
    }

    /** The reminders window's "Coming up" part: the next 7 days. */
    fun upcoming(today: LocalDate = LocalDate.now()): List<CleanStreamScheduleRules.Notice> =
        CleanStreamScheduleRules.upcoming(_entries.value, _reminders.value, today)

    /** Keys the reminders window has already shown (its number counts the others). */
    fun seenKeys(): Set<String> = prefs.getStringSet("shown_$profileId", emptySet()).orEmpty()

    /** The viewer closed this item of the reminders window. */
    fun dismiss(notice: CleanStreamScheduleRules.Notice) {
        val key = "dismissed_$profileId"
        val now = (_dismissed.value + notice.key).toList().takeLast(200).toSet()
        _dismissed.value = now
        prefs.edit().putStringSet(key, now).apply()
    }

    /** The reminders window showed these (its number counts the others). */
    fun markShown(notices: List<CleanStreamScheduleRules.Notice>) {
        val key = "shown_$profileId"
        val shown = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        notices.forEach { shown += it.key }
        // Keep the list short: only the last 200
        prefs.edit().putStringSet(key, shown.toList().takeLast(200).toSet()).apply()
    }

    // ---- loading ------------------------------------------------------------

    private data class Followed(val id: String, val type: String, val name: String, val poster: String?, val background: String?, val addonBaseUrl: String?)

    private suspend fun load(): List<Entry> {
        val library = withTimeoutOrNull(8_000L) { libraryRepository.libraryItems.first() }.orEmpty()
        val progress = withTimeoutOrNull(8_000L) { watchProgressRepository.allProgress.first() }.orEmpty()
        val recent = System.currentTimeMillis() - 120L * 24 * 60 * 60 * 1000
        val followed = LinkedHashMap<String, Followed>()
        library.forEach { item ->
            val type = normalType(item.type) ?: return@forEach
            followed.putIfAbsent(item.id, Followed(item.id, type, item.name, item.poster, item.background, item.addonBaseUrl))
        }
        progress.filter { normalType(it.contentType) == "series" && it.lastWatched >= recent }
            .sortedByDescending { it.lastWatched }
            .forEach { p -> followed.putIfAbsent(p.contentId, Followed(p.contentId, "series", p.name, p.poster, p.backdrop, p.addonBaseUrl)) }
        val list = followed.values.take(MAX_TITLES)
        val language = if (CleanStreamSettings.current.arabic) "ar-SA" else "en-US"
        val today = LocalDate.now()
        val gate = Semaphore(4)
        val found = kotlinx.coroutines.coroutineScope {
            list.map { f -> async { gate.withPermit { runCatching { entryFor(f, language, today) }.getOrNull() } } }.awaitAll()
        }.filterNotNull()
        // Ask the server once for the clean shields of all of them
        found.map { it.id.substringBefore(':') }.filter { it.matches(Regex("tt\\d+")) }.distinct()
            .forEach { id -> CleanStreamBadges.request(id, isShow = found.any { e -> e.id.startsWith(id) && e.type == "series" }) }
        return CleanStreamScheduleRules.sorted(found, today)
    }

    private fun normalType(type: String?): String? = when (type?.lowercase()) {
        "series", "tv", "show" -> "series"
        "movie", "film" -> "movie"
        else -> null
    }

    private suspend fun entryFor(f: Followed, language: String, today: LocalDate): Entry? {
        // A reminded film is kept after its date (until an add-on has it), so the reminder is part of the key
        val reminded = f.type == "movie" && f.id in _reminders.value
        val cacheKey = "${f.id}|$language|$reminded"
        cache[cacheKey]?.let { (at, entry) -> if (System.currentTimeMillis() - at < CACHE_MS) return entry }
        val tmdbId = tmdbService.ensureTmdbId(f.id, if (f.type == "series") "tv" else "movie")?.toIntOrNull() ?: return null
        val entry = if (f.type == "series") showEntry(f, tmdbId, language, today) else movieEntry(f, tmdbId, language, today, reminded)
        cache[cacheKey] = System.currentTimeMillis() to entry
        return entry
    }

    private fun showEntry(f: Followed, tmdbId: Int, language: String, today: LocalDate): Entry? {
        val show = tmdb("tv/$tmdbId", language) ?: return null
        val next = show.optJSONObject("next_episode_to_air")
        val last = show.optJSONObject("last_episode_to_air")
        val (kind, useNext) = CleanStreamScheduleRules.showKind(
            show.optString("status"), show.optString("first_air_date"),
            next?.optString("air_date"), last?.optString("air_date"), today,
        )
        val ep = if (useNext) next else if (kind == Kind.EPISODE) last else null
        val date = when (kind) {
            Kind.PREMIERE -> ep?.optString("air_date")?.takeIf { it.isNotBlank() } ?: show.optString("first_air_date")
            Kind.EPISODE -> ep?.optString("air_date")
            else -> null
        }
        return Entry(
            id = f.id,
            type = "series",
            title = show.optString("name").ifBlank { f.name },
            poster = image(show.optString("poster_path"), "w342") ?: f.poster,
            backdrop = image(show.optString("backdrop_path"), "w1280") ?: f.background,
            still = ep?.let { image(it.optString("still_path"), "w780") },
            network = show.optJSONArray("networks")?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() },
            kind = kind,
            date = date?.takeIf { it.isNotBlank() },
            season = ep?.optInt("season_number")?.takeIf { it > 0 },
            episode = ep?.optInt("episode_number")?.takeIf { it > 0 },
            episodeName = ep?.optString("name")?.takeIf { it.isNotBlank() },
            overview = (ep?.optString("overview")?.takeIf { it.isNotBlank() } ?: show.optString("overview")).takeIf { it.isNotBlank() },
            episodeType = ep?.optString("episode_type")?.takeIf { it.isNotBlank() },
            runtime = ep?.optInt("runtime")?.takeIf { it > 0 },
            addonBaseUrl = f.addonBaseUrl,
            episodeOverview = ep?.optString("overview")?.takeIf { it.isNotBlank() },
            // The episode out in the last days, when the entry already shows the next one
            // (the reminders window keeps it for 3 days)
            latest = if (useNext && last != null &&
                (CleanStreamScheduleRules.daysUntil(last.optString("air_date"), today) ?: 1L) in -CleanStreamScheduleRules.NOTICE_DAYS..-1L
            ) {
                Entry(
                    id = f.id,
                    type = "series",
                    title = show.optString("name").ifBlank { f.name },
                    poster = image(show.optString("poster_path"), "w342") ?: f.poster,
                    backdrop = image(show.optString("backdrop_path"), "w1280") ?: f.background,
                    still = image(last.optString("still_path"), "w780"),
                    network = show.optJSONArray("networks")?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotBlank() },
                    kind = Kind.EPISODE,
                    date = last.optString("air_date").takeIf { it.isNotBlank() },
                    season = last.optInt("season_number").takeIf { it > 0 },
                    episode = last.optInt("episode_number").takeIf { it > 0 },
                    episodeName = last.optString("name").takeIf { it.isNotBlank() },
                    episodeOverview = last.optString("overview").takeIf { it.isNotBlank() },
                    addonBaseUrl = f.addonBaseUrl,
                )
            } else null,
        )
    }

    private fun movieEntry(f: Followed, tmdbId: Int, language: String, today: LocalDate, reminded: Boolean): Entry? {
        val movie = tmdb("movie/$tmdbId", language, "release_dates") ?: return null
        val releases = mutableListOf<CleanStreamScheduleRules.Release>()
        val results = movie.optJSONObject("release_dates")?.optJSONArray("results")
        for (i in 0 until (results?.length() ?: 0)) {
            val country = results!!.getJSONObject(i)
            val region = country.optString("iso_3166_1")
            val dates = country.optJSONArray("release_dates") ?: continue
            for (j in 0 until dates.length()) {
                val r = dates.getJSONObject(j)
                releases += CleanStreamScheduleRules.Release(region, r.optInt("type"), r.optString("release_date"))
            }
        }
        // Films already out at home are not followed any more, unless a reminder waits for an
        // add-on to have them (CleanStreamFilmWatch)
        val (kind, date) = CleanStreamScheduleRules.movieUpcoming(releases, today)
            ?: if (reminded) Kind.DIGITAL to CleanStreamScheduleRules.outAtHomeSince(releases) else return null
        return Entry(
            id = f.id,
            type = "movie",
            title = movie.optString("title").ifBlank { f.name },
            poster = image(movie.optString("poster_path"), "w342") ?: f.poster,
            backdrop = image(movie.optString("backdrop_path"), "w1280") ?: f.background,
            kind = kind,
            date = date,
            overview = movie.optString("overview").takeIf { it.isNotBlank() },
            runtime = movie.optInt("runtime").takeIf { it > 0 },
            addonBaseUrl = f.addonBaseUrl,
        )
    }

    private fun image(path: String?, size: String): String? =
        path?.takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/$size$it" }

    private fun tmdb(path: String, language: String, extra: String? = null): JSONObject? {
        val url = buildString {
            append("https://api.themoviedb.org/3/").append(path)
            append("?api_key=").append(URLEncoder.encode(BuildConfig.TMDB_API_KEY, "UTF-8"))
            append("&language=").append(language)
            if (extra != null) append("&append_to_response=").append(extra)
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 10_000
        return try {
            if (conn.responseCode !in 200..299) null
            else JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "CleanStreamSchedule"
        private const val MAX_TITLES = 120
        private const val CACHE_MS = 12 * 60 * 60 * 1000L
    }
}
