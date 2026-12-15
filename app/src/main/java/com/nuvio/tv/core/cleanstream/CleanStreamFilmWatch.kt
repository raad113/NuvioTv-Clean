package com.nuvio.tv.core.cleanstream

import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.streams.supportsStreamResource
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.StreamRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * NuvioTv-Clean: film reminders by a real stream (the owner's choice, December 2026, after
 * nuvio-native-legacy's Agenda). A film's digital date often comes before any add-on has it, so
 * for each film with "Remind me" whose digital date has come, the TV asks the installed stream
 * add-ons (never before that date; the owner's rule), every 6 hours while
 * the app is open and no film plays, whether they have it, and in 4K. A 4K stream = "Now
 * available in 4K"; streams without 4K for 14 days = "Now available in HD" (the owner's option 2,
 * so no reminder waits forever). The rules are `CleanStreamScheduleRules.filmCheck`; the result
 * shows in the reminders window (CleanStreamNoticeBell). Only the add-ons are asked (one request
 * each, like opening the film's page), not local plugins, and no stream is opened.
 */
@Singleton
class CleanStreamFilmWatch @Inject constructor(
    private val schedule: CleanStreamSchedule,
    private val addonRepository: AddonRepository,
    private val streamRepository: StreamRepository,
    private val profileManager: ProfileManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** Started once by MainActivity; checks quietly in the background. */
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            delay(START_DELAY_MS)
            while (isActive) {
                runCatching { checkDue() }.onFailure { Log.w(TAG, "Film check failed: ${it.message}") }
                delay(TICK_MS)
            }
        }
    }

    private suspend fun checkDue() {
        if (paused) return
        val profile = profileManager.activeProfileId.value
        // The Schedule must have loaded for this profile (it lists the reminded films)
        if (schedule.loadedFor.value != profile) return
        val now = System.currentTimeMillis()
        for (film in schedule.remindedFilms()) {
            if (paused || profileManager.activeProfileId.value != profile) return
            // Not before its digital (at home) date: nothing found earlier counts
            if (!CleanStreamScheduleRules.outAtHome(film, java.time.LocalDate.now())) continue
            val (state, checkedAt) = schedule.filmState(profile, film.id)
            if (state.found != null || now - checkedAt < CHECK_EVERY_MS) continue
            val best = bestHeight(film.id) ?: continue // add-ons couldn't be asked: try at the next tick
            val next = CleanStreamScheduleRules.filmCheck(state, best.first, best.second, System.currentTimeMillis())
            schedule.saveFilmState(profile, film.id, next, System.currentTimeMillis())
            Log.i(TAG, "Film ${film.id}: best ${best.first}p, any=${best.second} -> ${next.found ?: "waiting"}")
        }
    }

    /**
     * The best picture height the add-ons offer for [id] and whether they offer anything;
     * null when no add-on could be asked at all.
     */
    private suspend fun bestHeight(id: String): Pair<Int, Boolean>? {
        val addons = withTimeoutOrNull(8_000L) { addonRepository.getInstalledAddons().first() }
            ?.enabledAddons()
            ?.filter { it.supportsStreamResource("movie", id) }
            .orEmpty()
        if (addons.isEmpty()) return null
        var best = 0
        var any = false
        var answered = false
        for (addon in addons) {
            if (paused) return null
            val result = withTimeoutOrNull(ADDON_TIMEOUT_MS) { streamRepository.getStreamsFromAddon(addon, "movie", id) }
            if (result !is NetworkResult.Success) continue
            answered = true
            for (stream in result.data) {
                any = true
                val text = listOfNotNull(
                    stream.name, stream.title, stream.description, stream.quality,
                    stream.behaviorHints?.filename,
                ).joinToString(" ")
                best = maxOf(best, CleanStreamScheduleRules.streamHeight(text))
                if (best >= 2160) return best to true
            }
        }
        return if (answered) best to any else null
    }

    companion object {
        private const val TAG = "CleanStreamFilmWatch"
        private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
        private const val TICK_MS = 10 * 60 * 1000L
        private const val START_DELAY_MS = 45_000L
        private const val ADDON_TIMEOUT_MS = 20_000L

        /** True while a film plays (or the profile picker shows): no checks then. */
        @Volatile var paused: Boolean = false
    }
}
