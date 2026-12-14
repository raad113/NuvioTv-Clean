package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * NuvioTv-Clean: family-friendly scene skipping powered by a CleanStream server.
 *
 * The player asks [CleanStreamClient] for the skip list of the title being
 * watched, then jumps over flagged scenes (or mutes them, for language) while
 * it plays. Everything here is self-contained so the rest of the app does not
 * need new dependencies.
 */

/** Filter categories shown in settings, with the labels used on screen. */
enum class CleanStreamCategory(val key: String, val label: String, val defaultLevel: CleanStreamLevel) {
    Nudity("nudity", "Nudity", CleanStreamLevel.High),
    Sex("sex", "Sexual content / kissing", CleanStreamLevel.High),
    Violence("violence", "Violence", CleanStreamLevel.Medium),
    // On by default: the server leaves out every word mute when this is Off, and muting
    // a word costs nothing (December 2026; "Off" was the default before)
    Language("language", "Language (muted)", CleanStreamLevel.High),
    Drugs("drugs", "Drugs / alcohol", CleanStreamLevel.Off),
    Fear("fear", "Frightening scenes", CleanStreamLevel.Off),
}

/**
 * How strict a filter is. High skips every flagged scene in the category,
 * Medium skips medium and strong scenes, Low skips only the strongest.
 */
enum class CleanStreamLevel(val key: String, val label: String, val strictness: Int) {
    Off("off", "Off", 0),
    Low("low", "Low (strongest only)", 1),
    Medium("medium", "Medium", 2),
    High("high", "High (skip all)", 3);

    fun next(): CleanStreamLevel = entries[(ordinal + 1) % entries.size]

    companion object {
        fun from(key: String?): CleanStreamLevel? = entries.firstOrNull { it.key == key }
    }
}

data class CleanStreamConfig(
    val enabled: Boolean,
    val serverUrl: String,
    val levels: Map<CleanStreamCategory, CleanStreamLevel>,
    /** Extra time skipped before and after every scene, to cover small timing differences. */
    val marginMs: Long = 1_000L,
    /** Moves every skip later (positive) or earlier (negative), for a differently timed copy. */
    val offsetMs: Long = 0L,
    /** Severity given to scenes marked with the shield button: "low", "medium" or "high". */
    val quickSeverity: String = "medium",
    /** Per profile: mute strong language found in the subtitles. */
    val subtitleMuteEnabled: Boolean = true, // on by default for every profile
    /** Per profile: extra words to mute, separated by commas. */
    val customMuteWords: String = "",
    /** Per profile: show a "Skip" button to press (the default), or skip scenes by themselves. */
    val skipWithButton: Boolean = true,
    /** Per profile: let unconfirmed scenes play and ask afterwards whether they were right (off by default). */
    val reviewScenes: Boolean = false,
    /** This TV's trusted-editor key (created by the server owner on /admin), or empty. */
    val editorKey: String = "",
    /** Send crash and error reports to the CleanStream server (on by default since December 2026; the viewer can turn it off). */
    val sendCrashReports: Boolean = true, // on by default (the owner's choice, December 2026)
    /** Show the Nuvio Clean rows and collections first on Home (on by default). */
    val cleanRowsFirst: Boolean = true,
    /** Nuvio Clean's player texts in Arabic instead of English. */
    val arabic: Boolean = false,
    /** Editors: check the picture with NudeNet while watching and send possible scenes as hints (off by default). */
    val aiHintsEnabled: Boolean = false,
    /** AI scenes found ahead of playback: nudity blurred, kissing/sex skipped or asked (CleanStreamSceneRules). */
    val aiScenesEnabled: Boolean = false,
    /**
     * Editors: validation mode (whole TV, off by default). On adults' profiles nothing is
     * skipped or blurred and every scene gets the "Was it right?" card after it plays, so the
     * editor sees each mark and AI scene and judges it. Children's profiles ignore it.
     */
    val validationMode: Boolean = false,
    /**
     * AI scenes on adults' profiles: true = blurred, whatever What to skip says (test mode,
     * the owner's choice, default); false = follow What to skip (skipped, the scene card, or blurred).
     */
    val aiBlurAll: Boolean = true,
    /** Editors' test: play films as if nobody had marked them, so only the AI hides scenes. */
    val aiAloneTest: Boolean = false,
    /** The opening sound with the opening animation (on by default). */
    val welcomeSound: Boolean = true,
    /** Which opening sound: "logo" (Shimmer, default), "chime" or "off" (CleanStreamWelcomeSound). */
    val welcomeSoundStyle: String = "logo",
    /** The opening animation each time the app comes to the screen (whole TV, on by default). */
    val openingIntro: Boolean = true,
    /** Per profile: a "My Library" row on Home (on by default; the owner's request, December 2026). */
    val libraryRow: Boolean = true,
    /**
     * Per profile: the kinds of scene the scene card asks about (CleanStreamFilterChoices
     * Kind names); every other flagged kind is skipped by itself. Until the profile chose
     * in "What to skip": every kind on adults' profiles, none on children's.
     */
    val askKinds: Set<String> = emptySet(),
)

/** Choices offered in settings, cycled by pressing the row. */
object CleanStreamTiming {
    val MARGINS_MS = listOf(0L, 1_000L, 2_000L, 3_000L, 5_000L)
    val OFFSETS_MS = listOf(0L, 500L, 1_000L, 2_000L, 3_000L, 5_000L, -5_000L, -3_000L, -2_000L, -1_000L, -500L)

    fun nextAfter(options: List<Long>, current: Long): Long =
        options[(options.indexOf(current).coerceAtLeast(0) + 1) % options.size]

    fun label(ms: Long): String {
        val seconds = ms / 1000.0
        val text = if (seconds % 1.0 == 0.0) seconds.toLong().toString() else seconds.toString()
        return if (ms > 0) "+$text s" else "$text s"
    }
}

// CleanSkip (one stretch of video to skip, or for channel "audio" to mute) is in CleanStreamRules.kt

/**
 * Timing fingerprint of one copy of a film: the start and end times of its
 * subtitle lines (never the text). Two copies of the same film have the same
 * pattern of speech, so comparing fingerprints tells how one copy's times map
 * onto another's, even across frame rates, cuts and languages.
 */
/**
 * The copy (file) being played, sent with marks and confirmations so the stream list
 * can put the same copy first ("Best for this TV"). Only the file name and size: never
 * a link (links can hold personal tokens).
 */
data class CleanStreamCopy(val name: String, val size: Long?) {
    fun toJson(): JSONObject = JSONObject().put("name", name).apply { size?.let { put("size", it) } }

    companion object {
        fun of(filename: String?, description: String?, size: Long?): CleanStreamCopy? {
            val name = (filename?.takeIf { it.isNotBlank() } ?: description?.lineSequence()?.firstOrNull())
                ?.replace(Regex("https?://\\S+"), " ")
                ?.substringBefore('?')
                ?.trim()
                ?.take(200)
                .orEmpty()
            if (name.length < 4 && (size == null || size <= 0)) return null
            return CleanStreamCopy(name, size?.takeIf { it > 0 })
        }
    }
}

data class TimingRef(
    /** "embedded" (subtitles inside the video file) or "subtitle" (an add-on subtitle). */
    val kind: String,
    val durationMs: Long?,
    /** (startMs, endMs) of each subtitle line, in time order. */
    val cues: List<Pair<Long, Long>>,
) {
    /** The same id the server gives this fingerprint (first 16 hex digits of a SHA-256). */
    fun id(): String {
        val text = cues.joinToString(",", "[", "]") { (s, e) -> "[$s,$e]" }
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind)
        durationMs?.let { put("durationMs", it) }
        put("cues", org.json.JSONArray().apply {
            cues.forEach { (s, e) -> put(org.json.JSONArray().put(s).put(e)) }
        })
    }

    companion object {
        /** Lowest and highest line counts the server accepts. */
        const val MIN_CUES = 50
        const val MAX_CUES = 6000

        fun fromJson(json: JSONObject): TimingRef? {
            val array = json.optJSONArray("cues") ?: return null
            val cues = (0 until array.length()).mapNotNull { i ->
                val pair = array.optJSONArray(i) ?: return@mapNotNull null
                val start = pair.optLong(0, -1)
                val end = pair.optLong(1, -1)
                if (start < 0 || end <= start) null else start to end
            }
            if (cues.size < MIN_CUES) return null
            return TimingRef(
                kind = json.optString("kind", "subtitle"),
                durationMs = json.optLong("durationMs", 0).takeIf { it > 0 },
                cues = cues,
            )
        }
    }
}

/**
 * Skips for one title: [skips] apply automatically (confirmed, or this
 * device's own); [pending] are other viewers' unconfirmed marks, offered as a
 * "Skip" prompt instead of being skipped silently.
 */
data class CleanStreamSkips(
    val skips: List<CleanSkip> = emptyList(),
    val pending: List<CleanSkip> = emptyList(),
    /** Timing corrections viewers made for skips without a fingerprint, per copy. */
    val corrections: List<TimingCorrection> = emptyList(),
    /** Dialogue quoted by skips without a fingerprint, to line those skips up by the subtitle. */
    val anchors: List<DialogueAnchor> = emptyList(),
    /** Where these came from: the server, the copy saved on this TV, or nowhere (failed). */
    val source: SkipsSource = SkipsSource.SERVER,
    /** For a saved copy: when it was saved (milliseconds since 1970). */
    val savedAtMs: Long? = null,
    /** For a failure: why, in a few words (for the sync report). */
    val failure: String? = null,
    /** Scenes other TVs' AI found on this title, each on the copy it was seen on (blurred on every TV). */
    val aiScenes: List<SharedAiScene> = emptyList(),
)

/**
 * A scene another TV's AI found (shared by the server, December 2026): [startMs]-[endMs] on the
 * copy with fingerprint [refId]; [kind] is "kissing", "sex" or "nudity".
 */
data class SharedAiScene(val refId: String, val startMs: Long, val endMs: Long, val kind: String)

/** A line of dialogue (as quoted, maybe censored) heard at [timeMs] in the skip data's copy. */
data class DialogueAnchor(val timeMs: Long, val text: String)

/** On the copy with fingerprint [refId], skips without a fingerprint belong [offsetMs] later. */
data class TimingCorrection(val refId: String, val offsetMs: Long)

/**
 * Settings stored in plain SharedPreferences and exposed as a StateFlow.
 */
object CleanStreamSettings {
    private const val PREFS = "clean_stream_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SERVER = "server_url"
    private const val KEY_EDITOR = "editor_key"
    private const val KEY_APP_ID = "app_id"
    private const val KEY_SEND_REPORTS = "send_crash_reports"
    private const val KEY_CLEAN_ROWS_FIRST = "clean_rows_first"
    private const val KEY_ARABIC = "clean_text_arabic"

    /**
     * A random ID made once for this app install, so the server can keep this
     * TV's contributor record (how many of its marks were confirmed) when the
     * internet address changes. It is random characters, nothing about the
     * viewer or the TV.
     */
    @Volatile var appId: String = ""
        private set
    private const val KEY_MARGIN = "margin_ms"
    private const val KEY_OFFSET = "offset_ms"
    private const val KEY_QUICK_SEVERITY = "quick_severity"
    private const val KEY_SUB_MUTE_PREFIX = "subtitle_mute_enabled_"
    private const val KEY_SUB_WORDS_PREFIX = "subtitle_mute_words_"
    private const val KEY_SKIP_BUTTON_PREFIX = "skip_with_button_"
    private const val KEY_REVIEW_PREFIX = "review_scenes_"
    private const val KEY_LIBRARY_ROW_PREFIX = "library_row_"
    private const val KEY_AI_HINTS = "ai_hints_enabled"
    private const val KEY_VALIDATION = "validation_mode"
    private const val KEY_AI_BLUR_ALL = "ai_blur_all"
    private const val KEY_AI_ALONE = "ai_alone_test"
    private const val KEY_AI_SCENES = "ai_scenes_enabled"
    private const val KEY_WELCOME_SOUND = "welcome_sound"
    private const val KEY_WELCOME_SOUND_STYLE = "welcome_sound_style"
    private const val KEY_OPENING_INTRO = "opening_intro"

    /** The Nuvio profile whose subtitle-muting settings are in use. */
    private var activeProfileId: Int = 1
    /** The profile whose per-profile settings are in use. */
    val currentProfileId: Int get() = activeProfileId

    /** Used until the viewer enters their own server in settings. */
    const val DEFAULT_SERVER_URL = "https://familyskips.duckdns.org"

    private var prefs: SharedPreferences? = null
    private val state = MutableStateFlow(defaultConfig())

    private fun defaultConfig() = CleanStreamConfig(
        enabled = true,
        serverUrl = DEFAULT_SERVER_URL,
        levels = CleanStreamCategory.entries.associateWith { it.defaultLevel },
    )

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        // The last skips downloaded for each title, for when the server can't be reached
        CleanStreamClient.savedSkips = CleanStreamSavedSkips(java.io.File(context.applicationContext.filesDir, "cleanstream_skips"))
        appId = p.getString(KEY_APP_ID, null) ?: java.util.UUID.randomUUID().toString().replace("-", "").also {
            p.edit().putString(KEY_APP_ID, it).apply()
        }
        state.value = CleanStreamConfig(
            enabled = p.getBoolean(KEY_ENABLED, true),
            serverUrl = p.getString(KEY_SERVER, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER_URL,
            levels = levelsFor(p, activeProfileId),
            marginMs = p.getLong(KEY_MARGIN, 1_000L),
            offsetMs = p.getLong(KEY_OFFSET, 0L),
            quickSeverity = p.getString(KEY_QUICK_SEVERITY, null) ?: "medium",
            subtitleMuteEnabled = p.getBoolean(KEY_SUB_MUTE_PREFIX + activeProfileId, true),
            customMuteWords = p.getString(KEY_SUB_WORDS_PREFIX + activeProfileId, null) ?: "",
            skipWithButton = p.getBoolean(KEY_SKIP_BUTTON_PREFIX + activeProfileId, defaultSkipWithButton(activeProfileId)),
            reviewScenes = p.getBoolean(KEY_REVIEW_PREFIX + activeProfileId, false),
            libraryRow = p.getBoolean(KEY_LIBRARY_ROW_PREFIX + activeProfileId, true),
            askKinds = askKindsFor(p, activeProfileId),
            editorKey = p.getString(KEY_EDITOR, null) ?: "",
            sendCrashReports = p.getBoolean(KEY_SEND_REPORTS, true),
            cleanRowsFirst = p.getBoolean(KEY_CLEAN_ROWS_FIRST, true),
            arabic = p.getBoolean(KEY_ARABIC, false),
            aiHintsEnabled = p.getBoolean(KEY_AI_HINTS, false),
            aiScenesEnabled = p.getBoolean(KEY_AI_SCENES, false),
            validationMode = p.getBoolean(KEY_VALIDATION, false),
            aiBlurAll = p.getBoolean(KEY_AI_BLUR_ALL, true),
            aiAloneTest = p.getBoolean(KEY_AI_ALONE, false),
            welcomeSound = p.getBoolean(KEY_WELCOME_SOUND, true),
            // The new "logo reveal" sound unless the viewer chose another (December 2026)
            welcomeSoundStyle = p.getString(KEY_WELCOME_SOUND_STYLE, null)
                ?.takeIf { it in CleanStreamWelcomeSound.STYLES } ?: "logo",
            openingIntro = p.getBoolean(KEY_OPENING_INTRO, true),
        )
    }

    fun setWelcomeSoundStyle(style: String) {
        prefs?.edit()?.putString(KEY_WELCOME_SOUND_STYLE, style)?.putBoolean(KEY_WELCOME_SOUND, style != "off")?.apply()
        state.value = state.value.copy(welcomeSoundStyle = style, welcomeSound = style != "off")
    }

    fun setOpeningIntro(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_OPENING_INTRO, enabled)?.apply()
        state.value = state.value.copy(openingIntro = enabled)
    }

    fun setWelcomeSound(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_WELCOME_SOUND, enabled)?.apply()
        state.value = state.value.copy(welcomeSound = enabled)
    }

    fun setAiHintsEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AI_HINTS, enabled)?.apply()
        state.value = state.value.copy(aiHintsEnabled = enabled)
    }

    fun setAiAloneTest(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AI_ALONE, enabled)?.apply()
        state.value = state.value.copy(aiAloneTest = enabled)
    }

    fun setAiBlurAll(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AI_BLUR_ALL, enabled)?.apply()
        state.value = state.value.copy(aiBlurAll = enabled)
    }

    fun setValidationMode(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_VALIDATION, enabled)?.apply()
        state.value = state.value.copy(validationMode = enabled)
    }

    fun setAiScenesEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AI_SCENES, enabled)?.apply()
        state.value = state.value.copy(aiScenesEnabled = enabled)
    }

    fun setArabic(arabic: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ARABIC, arabic)?.apply()
        state.value = state.value.copy(arabic = arabic)
    }

    /**
     * Once per profile: the Nuvio Clean rows were moved to the top of a row order the
     * viewer had saved before (see HomeViewModel.rebuildCatalogOrder). After that the
     * viewer's own moves are kept.
     */
    fun cleanRowsPlaced(): Boolean = prefs?.getBoolean("clean_rows_placed_v1_$activeProfileId", false) == true

    fun setCleanRowsPlaced() {
        prefs?.edit()?.putBoolean("clean_rows_placed_v1_$activeProfileId", true)?.apply()
    }

    fun setCleanRowsFirst(first: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CLEAN_ROWS_FIRST, first)?.apply()
        state.value = state.value.copy(cleanRowsFirst = first)
    }

    fun setSendCrashReports(send: Boolean) {
        prefs?.edit()?.putBoolean(KEY_SEND_REPORTS, send)?.apply()
        state.value = state.value.copy(sendCrashReports = send)
    }

    /** Save (or clear, with "") this TV's trusted-editor key. */
    fun setEditorKey(key: String) {
        val clean = key.trim()
        prefs?.edit()?.putString(KEY_EDITOR, clean)?.apply()
        state.value = state.value.copy(editorKey = clean)
    }

    fun config(context: Context): StateFlow<CleanStreamConfig> {
        init(context)
        return state.asStateFlow()
    }

    val current: CleanStreamConfig get() = state.value

    /** Settings as a flow, for screens that redraw when they change. */
    val flow: StateFlow<CleanStreamConfig> get() = state.asStateFlow()

    fun setEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
        state.value = state.value.copy(enabled = enabled)
    }

    fun setServerUrl(url: String) {
        var clean = url.trim().trimEnd('/').ifBlank { DEFAULT_SERVER_URL }
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) clean = "https://$clean"
        // Keep the previous server when the address cannot be used at all
        if (runCatching { java.net.URL(clean).toURI() }.isFailure) return
        prefs?.edit()?.putString(KEY_SERVER, clean)?.apply()
        state.value = state.value.copy(serverUrl = clean)
    }

    fun setMargin(ms: Long) {
        prefs?.edit()?.putLong(KEY_MARGIN, ms)?.apply()
        state.value = state.value.copy(marginMs = ms)
    }

    fun setOffset(ms: Long) {
        prefs?.edit()?.putLong(KEY_OFFSET, ms)?.apply()
        state.value = state.value.copy(offsetMs = ms)
    }

    /** Called when the active Nuvio profile changes, to load that profile's settings. */
    fun setActiveProfile(context: Context, profileId: Int) {
        init(context)
        activeProfileId = profileId
        val p = prefs ?: return
        state.value = state.value.copy(
            subtitleMuteEnabled = p.getBoolean(KEY_SUB_MUTE_PREFIX + profileId, true),
            customMuteWords = p.getString(KEY_SUB_WORDS_PREFIX + profileId, null) ?: "",
            skipWithButton = p.getBoolean(KEY_SKIP_BUTTON_PREFIX + profileId, defaultSkipWithButton(profileId)),
            reviewScenes = p.getBoolean(KEY_REVIEW_PREFIX + profileId, false),
            levels = levelsFor(p, profileId),
            libraryRow = p.getBoolean(KEY_LIBRARY_ROW_PREFIX + profileId, true),
            askKinds = askKindsFor(p, profileId),
        )
    }

    private const val KEY_ASK_KINDS_PREFIX = "ask_kinds_"

    /** The kinds the card asks about: the profile's own choice, else all (adults) or none (children). */
    private fun askKindsFor(p: SharedPreferences, profileId: Int): Set<String> =
        p.getStringSet(KEY_ASK_KINDS_PREFIX + profileId, null)?.toSet()
            ?: if (p.getBoolean(KEY_SKIP_BUTTON_PREFIX + profileId, defaultSkipWithButton(profileId)))
                CleanStreamFilterChoices.Kind.entries.filter { it.canAsk }.map { it.name }.toSet()
            else emptySet()

    /** A profile's card kinds now (Kind names). */
    fun askKindsFor(context: Context, profileId: Int): Set<String> {
        init(context)
        return prefs?.let { askKindsFor(it, profileId) } ?: emptySet()
    }

    /** Save the kinds the card asks about for [profileId]. */
    fun setAskKindsFor(context: Context, profileId: Int, kinds: Set<String>) {
        init(context)
        val p = prefs ?: return
        p.edit().putStringSet(KEY_ASK_KINDS_PREFIX + profileId, kinds).apply()
        if (profileId == activeProfileId) state.value = state.value.copy(askKinds = kinds)
    }

    /** This profile: show a "My Library" row on Home. */
    fun setLibraryRow(show: Boolean) {
        prefs?.edit()?.putBoolean(KEY_LIBRARY_ROW_PREFIX + activeProfileId, show)?.apply()
        state.value = state.value.copy(libraryRow = show)
    }

    // ---- filter levels, per profile (December 2026; one for the whole TV before) ----

    private const val KEY_FILTERS_ASKED_PREFIX = "filters_asked_"

    /**
     * A profile's filter levels: its own ("level_<category>_<profile>"), else the levels
     * the whole TV had before they were per profile ("level_<category>"), else defaults.
     */
    private fun levelsFor(p: SharedPreferences, profileId: Int): Map<CleanStreamCategory, CleanStreamLevel> =
        CleanStreamCategory.entries.associateWith { cat ->
            CleanStreamLevel.from(p.getString("level_${cat.key}_$profileId", null))
                ?: CleanStreamLevel.from(p.getString("level_${cat.key}", null))
                ?: cat.defaultLevel
        }

    /** A profile's levels as category key -> level key (for CleanStreamFilterChoices). */
    fun levelKeysFor(context: Context, profileId: Int): Map<String, String> {
        init(context)
        val p = prefs ?: return emptyMap()
        return levelsFor(p, profileId).entries.associate { (cat, level) -> cat.key to level.key }
    }

    val defaultLevelKeys: Map<String, String>
        get() = CleanStreamCategory.entries.associate { it.key to it.defaultLevel.key }

    /** Save a profile's levels (category key -> level key) and that it was asked "What to skip". */
    fun setLevelsFor(context: Context, profileId: Int, levels: Map<String, String>) {
        init(context)
        val p = prefs ?: return
        val edit = p.edit()
        levels.forEach { (cat, level) -> edit.putString("level_${cat}_$profileId", level) }
        edit.putBoolean(KEY_FILTERS_ASKED_PREFIX + profileId, true).apply()
        if (profileId == activeProfileId) state.value = state.value.copy(levels = levelsFor(p, profileId))
    }

    /** Whether this profile was asked "What should Nuvio Clean skip?" (Create Profile or once on Home). */
    fun filtersAsked(profileId: Int): Boolean = prefs?.getBoolean(KEY_FILTERS_ASKED_PREFIX + profileId, false) == true

    fun setFiltersAsked(profileId: Int) {
        prefs?.edit()?.putBoolean(KEY_FILTERS_ASKED_PREFIX + profileId, true)?.apply()
    }

    private const val KEY_TITLE_OFFSET_PREFIX = "title_offset_"

    /** This device's timing adjustment for one title (null when none was set). */
    fun titleOffset(contentKey: String): Long? =
        prefs?.takeIf { it.contains(KEY_TITLE_OFFSET_PREFIX + contentKey) }?.getLong(KEY_TITLE_OFFSET_PREFIX + contentKey, 0L)

    fun setTitleOffset(contentKey: String, offsetMs: Long?) {
        prefs?.edit()?.apply {
            if (offsetMs == null) remove(KEY_TITLE_OFFSET_PREFIX + contentKey)
            else putLong(KEY_TITLE_OFFSET_PREFIX + contentKey, offsetMs)
        }?.apply()
    }

    private const val KEY_LEARNED_SHIFT_PREFIX = "learned_shift_"

    /**
     * How far the scenes without a fingerprint were moved the last time this copy
     * ([copyKey]: title and file) was lined up, used straight away the next time it
     * plays, before the alignment has finished. Null when not known.
     */
    fun learnedShift(copyKey: String): Long? =
        prefs?.takeIf { it.contains(KEY_LEARNED_SHIFT_PREFIX + copyKey) }?.getLong(KEY_LEARNED_SHIFT_PREFIX + copyKey, 0L)

    fun setLearnedShift(copyKey: String, shiftMs: Long) {
        prefs?.edit()?.putLong(KEY_LEARNED_SHIFT_PREFIX + copyKey, shiftMs)?.apply()
    }

    private const val KEY_HINTS_DONE_PREFIX = "hints_done_"

    /** Hearing-impaired subtitle hints were already looked for on this copy (title and file). */
    fun hintsDone(copyKey: String): Boolean = prefs?.getBoolean(KEY_HINTS_DONE_PREFIX + copyKey, false) == true

    fun setHintsDone(copyKey: String) {
        prefs?.edit()?.putBoolean(KEY_HINTS_DONE_PREFIX + copyKey, true)?.apply()
    }

    /** This profile: true shows a "Skip" button for each scene instead of skipping by itself. */
    private const val KEY_SKIP_MODES_KEPT = "skip_modes_kept_v1"

    /**
     * How a profile handles scenes until someone chooses: the main profile (id 1) gets
     * the scene card (adults), every other profile skips by itself (children), so a
     * new child's profile is protected without anyone having to remember the setting.
     */
    fun defaultSkipWithButton(profileId: Int): Boolean = profileId == 1

    /**
     * Once, on the first start of a version with [defaultSkipWithButton]: profiles that
     * already exist keep the scene card they had (the old default for every profile).
     * Only profiles made after this get the children's default.
     */
    fun keepExistingSkipModesOnce(existingProfileIds: List<Int>) {
        val p = prefs ?: return
        if (p.getBoolean(KEY_SKIP_MODES_KEPT, false)) return
        val edit = p.edit()
        existingProfileIds.forEach { id ->
            if (!p.contains(KEY_SKIP_BUTTON_PREFIX + id)) edit.putBoolean(KEY_SKIP_BUTTON_PREFIX + id, true)
        }
        edit.putBoolean(KEY_SKIP_MODES_KEPT, true).apply()
    }

    /**
     * A new profile's kind, chosen when it is created: adults (true, the scene card) or
     * children and family (false, scenes skipped by themselves).
     */
    fun setSkipWithButtonFor(context: Context, profileId: Int, withButton: Boolean) {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putBoolean(KEY_SKIP_BUTTON_PREFIX + profileId, withButton).apply()
        if (profileId == activeProfileId) state.value = state.value.copy(skipWithButton = withButton, askKinds = askKindsFor(p, profileId))
    }

    /**
     * Who the profile is for (Settings: Family / Adults). It doesn't change what is
     * skipped: the card's kinds are saved as they are first, since without a saved
     * choice they follow this setting.
     */
    fun setSkipWithButton(withButton: Boolean) {
        val p = prefs
        p?.edit()?.putStringSet(KEY_ASK_KINDS_PREFIX + activeProfileId, state.value.askKinds)
            ?.putBoolean(KEY_SKIP_BUTTON_PREFIX + activeProfileId, withButton)?.apply()
        state.value = state.value.copy(skipWithButton = withButton)
    }

    /** This profile: watch unconfirmed scenes and say afterwards whether they were right. */
    fun setReviewScenes(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_REVIEW_PREFIX + activeProfileId, enabled)?.apply()
        state.value = state.value.copy(reviewScenes = enabled)
    }

    fun setSubtitleMuteEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_SUB_MUTE_PREFIX + activeProfileId, enabled)?.apply()
        state.value = state.value.copy(subtitleMuteEnabled = enabled)
    }

    fun setCustomMuteWords(words: String) {
        val clean = words.trim()
        prefs?.edit()?.putString(KEY_SUB_WORDS_PREFIX + activeProfileId, clean)?.apply()
        state.value = state.value.copy(customMuteWords = clean)
    }

    fun setQuickSeverity(severity: String) {
        prefs?.edit()?.putString(KEY_QUICK_SEVERITY, severity)?.apply()
        state.value = state.value.copy(quickSeverity = severity)
    }

    fun setLevel(category: CleanStreamCategory, level: CleanStreamLevel) {
        prefs?.edit()?.putString("level_${category.key}_$activeProfileId", level.key)?.apply()
        state.value = state.value.copy(levels = state.value.levels + (category to level))
    }
}

/**
 * Downloads skip data from the CleanStream server and turns it into [CleanSkip]s
 * according to the viewer's filter levels.
 */
object CleanStreamClient {
    private const val TAG = "CleanStream"
    private const val TIMEOUT_MS = 10_000

    private val severityRank = mapOf("low" to 1, "medium" to 2, "high" to 3)

    /**
     * Download the skips for a title from the CleanStream server. The server
     * applies the filter levels and the community trust rules.
     * @param contentId "tt1234567" for a movie or "tt1234567:season:episode" for an episode
     */
    suspend fun fetchSkips(contentId: String, config: CleanStreamConfig): CleanStreamSkips = withContext(Dispatchers.IO) {
        if (!config.enabled) return@withContext CleanStreamSkips()
        if (!Regex("^tt\\d+(:\\d+:\\d+)?$").matches(contentId)) return@withContext CleanStreamSkips()
        val levels = JSONObject().apply { config.levels.forEach { (cat, level) -> put(cat.key, level.key) } }
        val filterKey = levels.toString()
        val (code, body) = try {
            val id = URLEncoder.encode(contentId, "UTF-8")
            val query = URLEncoder.encode(filterKey, "UTF-8")
            requestWithStatus("GET", "${config.serverUrl.trimEnd('/')}/api/skips/$id?pending=1&config=$query")
        } catch (e: Exception) {
            -1 to null
        }
        if (body != null) {
            val parsed = runCatching { parseSkips(JSONObject(body)) }.getOrNull()
            if (parsed != null) {
                // Kept on the TV for the next time the server can't be reached
                savedSkips?.save(contentId, filterKey, body)
                return@withContext parsed
            }
        } else if (CleanStreamRules.serverAnswered(code)) {
            // The server answered that it knows nothing about this title: no scenes
            return@withContext CleanStreamSkips()
        }
        val why = when {
            body != null -> "unreadable answer"
            code < 0 -> "no connection"
            else -> "server answered $code"
        }
        Log.w(TAG, "Could not load skips for $contentId: $why")
        savedCopy(contentId, config, why) ?: CleanStreamSkips(source = SkipsSource.FAILED, failure = why)
    }

    /**
     * The skips saved on this TV the last time [contentId] was loaded with
     * these filter levels, or null when there are none.
     */
    fun savedCopy(contentId: String, config: CleanStreamConfig, why: String): CleanStreamSkips? {
        val levels = JSONObject().apply { config.levels.forEach { (cat, level) -> put(cat.key, level.key) } }
        val saved = savedSkips?.load(contentId, levels.toString()) ?: return null
        val parsed = runCatching { parseSkips(JSONObject(saved.body)) }.getOrNull() ?: return null
        return parsed.copy(source = SkipsSource.SAVED, savedAtMs = saved.savedAtMs, failure = why)
    }

    /** Skip lists saved on this TV (set up by [CleanStreamSettings.init]). */
    @Volatile internal var savedSkips: CleanStreamSavedSkips? = null

    private fun parseSkips(json: JSONObject): CleanStreamSkips = CleanStreamSkips(
        skips = parseList(json.optJSONArray("skips")),
        pending = parseList(json.optJSONArray("pending")),
        corrections = json.optJSONArray("corrections")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val refId = o.optString("refId").takeIf { it.matches(Regex("^[0-9a-f]{16}$")) } ?: return@mapNotNull null
                TimingCorrection(refId, o.optLong("offsetMs", 0))
            }
        }.orEmpty(),
        anchors = json.optJSONArray("anchors")?.let { a ->
            (0 until minOf(a.length(), 400)).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val text = o.optString("text").take(120).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val t = o.optLong("t", -1L).takeIf { it >= 0 } ?: return@mapNotNull null
                DialogueAnchor(t, text)
            }
        }.orEmpty(),
        aiScenes = json.optJSONArray("aiScenes")?.let { a ->
            (0 until minOf(a.length(), 200)).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val refId = o.optString("refId").takeIf { it.matches(Regex("^[0-9a-f]{16}$")) } ?: return@mapNotNull null
                val kind = o.optString("kind").takeIf { it == "kissing" || it == "sex" || it == "nudity" } ?: return@mapNotNull null
                val start = o.optLong("startMs", -1L).takeIf { it >= 0 } ?: return@mapNotNull null
                val end = o.optLong("endMs", -1L).takeIf { it > start } ?: return@mapNotNull null
                SharedAiScene(refId, start, end, kind)
            }
        }.orEmpty(),
    )

    /**
     * "Not a scene" about a scene another TV's AI found. An editor's answer removes it for
     * everyone at once; a viewer's counts as one vote (two remove it). True when it was removed.
     */
    suspend fun reportAiSceneWrong(serverUrl: String, contentId: String, scene: SharedAiScene): Boolean =
        withContext(Dispatchers.IO) {
            val id = URLEncoder.encode(contentId, "UTF-8")
            val payload = JSONObject().put("refId", scene.refId).put("startMs", scene.startMs).put("endMs", scene.endMs)
            val body = request("POST", "${serverUrl.trimEnd('/')}/api/ai-scenes/$id/wrong", payload.toString())
                ?: return@withContext false
            runCatching { JSONObject(body).optBoolean("removed") }.getOrDefault(false)
        }

    /**
     * Confirm ("up") or report ("down") a skip.
     * @param reason why it was reported, e.g. "timing"
     * @param ref this copy's timing fingerprint, sent with confirmations so a
     *            skip without one can be lined up on other copies afterwards
     */
    suspend fun vote(
        serverUrl: String,
        contentId: String,
        segmentId: String,
        up: Boolean,
        reason: String? = null,
        ref: TimingRef? = null,
        /** Where the viewer saw the skip on the copy [ref] describes (start to end, ms). */
        placed: Pair<Long, Long>? = null,
        /** The copy (file) it was confirmed on, for "Best for this TV". */
        copy: CleanStreamCopy? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val id = URLEncoder.encode(contentId, "UTF-8")
        val seg = URLEncoder.encode(segmentId, "UTF-8")
        val payload = JSONObject().put("vote", if (up) "up" else "down")
        reason?.let { payload.put("reason", it) }
        if (up && ref != null) {
            payload.put("ref", ref.toJson())
            // The fingerprint and the times must describe the same copy
            placed?.let { (start, end) -> payload.put("placed", JSONObject().put("startMs", start).put("endMs", end)) }
        }
        if (up) copy?.let { payload.put("copy", it.toJson()) }
        request("POST", "${serverUrl.trimEnd('/')}/api/vote/$id/$seg", payload.toString()) != null
    }

    /**
     * Share a timing correction: on the copy with fingerprint [ref], this
     * title's skips belong [offsetMs] later (negative: earlier).
     */
    suspend fun sendTiming(serverUrl: String, contentId: String, offsetMs: Long, ref: TimingRef): Boolean =
        withContext(Dispatchers.IO) {
            val id = URLEncoder.encode(contentId, "UTF-8")
            val payload = JSONObject().put("offsetMs", offsetMs).put("ref", ref.toJson()).toString()
            request("POST", "${serverUrl.trimEnd('/')}/api/timing/$id", payload) != null
        }

    /**
     * Send a crash or error report (blocking: call from a background thread).
     * Web addresses are removed first, since error messages can contain
     * stream links with personal tokens. True when the server accepted it.
     */
    fun sendReportNow(kind: String, text: String): Boolean {
        val clean = text.replace(Regex("https?://\\S+"), "[address removed]").take(20_000)
        val payload = JSONObject().put("kind", kind).put("text", clean).toString()
        return request("POST", "${CleanStreamSettings.current.serverUrl.trimEnd('/')}/api/reports", payload) != null
    }

    /** The copies (files) this title's scenes were marked on, the most used first. */
    suspend fun fetchMarkedCopies(serverUrl: String, contentId: String): List<CleanStreamBestCopy.MarkedCopy> =
        withContext(Dispatchers.IO) {
            val id = URLEncoder.encode(contentId, "UTF-8")
            val body = request("GET", "${serverUrl.trimEnd('/')}/api/copies/$id") ?: return@withContext emptyList()
            runCatching {
                val arr = JSONObject(body).optJSONArray("copies") ?: return@runCatching emptyList()
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    CleanStreamBestCopy.MarkedCopy(
                        name = o.optString("name", ""),
                        sizeBytes = o.optLong("size", 0L).takeIf { it > 0 },
                        byEditor = o.optBoolean("editor", false),
                    )
                }
            }.getOrDefault(emptyList())
        }

    @Volatile private var speedMbps: Double? = null
    @Volatile private var speedAt = 0L

    /**
     * This connection's speed in Mbps, timed on a 3 MB download from the skip server
     * (kept for 30 minutes), or null when it couldn't be measured.
     */
    suspend fun measureSpeedMbps(serverUrl: String): Double? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (speedMbps != null && now - speedAt < 30 * 60_000L) return@withContext speedMbps
        runCatching {
            val conn = java.net.URL("${serverUrl.trimEnd('/')}/api/speed").openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 5_000
            conn.readTimeout = 8_000
            try {
                conn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    var startedAt = 0L
                    var startBytes = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        // Start the clock after the first 256 KB, once the connection is up to speed
                        if (startedAt == 0L && total >= 256 * 1024) { startedAt = System.nanoTime(); startBytes = total }
                    }
                    val seconds = (System.nanoTime() - startedAt) / 1e9
                    if (startedAt == 0L || seconds <= 0.01) null
                    else (total - startBytes) * 8 / seconds / 1_000_000.0
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()?.also { speedMbps = it; speedAt = now }
    }

    private val refCache = java.util.concurrent.ConcurrentHashMap<String, TimingRef>()

    /** Download a timing fingerprint (they never change, so they are cached). */
    suspend fun fetchRef(serverUrl: String, refId: String): TimingRef? = withContext(Dispatchers.IO) {
        if (!Regex("^[0-9a-f]{16}$").matches(refId)) return@withContext null
        refCache[refId]?.let { return@withContext it }
        val body = request("GET", "${serverUrl.trimEnd('/')}/api/refs/$refId") ?: return@withContext null
        runCatching { TimingRef.fromJson(JSONObject(body)) }.getOrNull()?.also { refCache[refId] = it }
    }

    /**
     * Share a scene marked with the remote. Returns the server's status
     * ("approved" or "pending"), or null on failure.
     */
    suspend fun contribute(
        serverUrl: String,
        contentId: String,
        startMs: Long,
        endMs: Long,
        category: String,
        severity: String,
        comment: String,
        ref: TimingRef? = null,
        /** "both" skips the scene; "audio" only mutes it (strong language). */
        channel: String = "both",
        /** The copy (file) it was marked on, for "Best for this TV". */
        copy: CleanStreamCopy? = null,
    ): String? = withContext(Dispatchers.IO) {
        val id = URLEncoder.encode(contentId, "UTF-8")
        val payload = JSONObject()
            .put("startMs", startMs)
            .put("endMs", endMs)
            .put("category", category)
            .put("severity", severity)
            .put("channel", channel)
            .put("comment", comment)
            .put("contributor", "nuviotv-clean")
            .apply { ref?.let { put("ref", it.toJson()) } }
            .apply { copy?.let { put("copy", it.toJson()) } }
            .toString()
        val body = request("POST", "${serverUrl.trimEnd('/')}/api/contribute/$id", payload) ?: return@withContext null
        runCatching { JSONObject(body).optString("status", "pending") }.getOrDefault("pending")
    }

    /**
     * Trusted editors only: confirm every unconfirmed skip of a title, or make every
     * confirmed one unconfirmed again ([confirm] false). Returns the number changed,
     * or null when it failed (no editor key, no connection...).
     */
    suspend fun editorSetTitle(serverUrl: String, contentId: String, confirm: Boolean): Int? = withContext(Dispatchers.IO) {
        val id = URLEncoder.encode(contentId, "UTF-8")
        val payload = JSONObject().put("action", if (confirm) "confirm" else "unconfirm").toString()
        val body = request("POST", "${serverUrl.trimEnd('/')}/api/editor/titles/$id", payload) ?: return@withContext null
        runCatching { JSONObject(body).optInt("changed", 0) }.getOrNull()
    }

    /**
     * An English subtitle for [contentId] ("tt1234567" or "tt1234567:1:2") from
     * OpenSubtitles' public Stremio add-on, used only to time skips and mutes
     * when the viewer's own subtitle add-ons have no English one. Null if none.
     */
    suspend fun fetchEnglishSubtitle(contentId: String): com.nuvio.tv.domain.model.Subtitle? =
        fetchEnglishSubtitles(contentId, 1).firstOrNull()

    /** Up to [max] English subtitles for [contentId] from the same source (see above). */
    suspend fun fetchEnglishSubtitles(contentId: String, max: Int): List<com.nuvio.tv.domain.model.Subtitle> = withContext(Dispatchers.IO) {
        val found = mutableListOf<com.nuvio.tv.domain.model.Subtitle>()
        try {
            val type = if (contentId.contains(':')) "series" else "movie"
            val url = "https://opensubtitles-v3.strem.io/subtitles/$type/${URLEncoder.encode(contentId, "UTF-8").replace("%3A", ":")}.json"
            val connection = URL(url).openConnection() as HttpURLConnection
            val body = try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
                if (connection.responseCode != 200) return@withContext found
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
            val list = JSONObject(body).optJSONArray("subtitles") ?: return@withContext found
            for (i in 0 until list.length()) {
                if (found.size >= max) break
                val o = list.optJSONObject(i) ?: continue
                val lang = o.optString("lang").lowercase()
                val subUrl = o.optString("url")
                if ((lang == "eng" || lang == "en" || lang.startsWith("en-")) && subUrl.startsWith("http")) {
                    found += com.nuvio.tv.domain.model.Subtitle(
                        id = "nuvioclean-en-" + o.optString("id", i.toString()) + " " + o.optString("subtitleFileName"),
                        url = subUrl,
                        lang = "eng",
                        addonName = "OpenSubtitles (Nuvio Clean timing)",
                        addonLogo = null,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "No English subtitle for timing: ${e.message}")
        }
        found
    }

    /**
     * Send possible scenes found in a hearing-impaired subtitle, placed on this copy
     * ([ref] is its timing fingerprint), for an editor to check. True when accepted.
     */
    suspend fun sendHints(
        serverUrl: String,
        contentId: String,
        hints: List<CleanStreamSoundNotes.Hint>,
        ref: TimingRef,
        /** "subtitle" (sound notes) or "ai" (the picture check); kept apart on the server. */
        source: String = "subtitle",
    ): Boolean = withContext(Dispatchers.IO) {
        val id = URLEncoder.encode(contentId, "UTF-8").replace("%3A", ":")
        val list = org.json.JSONArray()
        hints.forEach { h ->
            list.put(JSONObject().put("startMs", h.startMs).put("endMs", h.endMs).put("kind", h.kind)
                .put("notes", org.json.JSONArray(h.notes)))
        }
        val payload = JSONObject().put("hints", list).put("ref", ref.toJson()).put("source", source).toString()
        request("POST", "${serverUrl.trimEnd('/')}/api/hints/$id", payload) != null
    }

    /**
     * Editors only: examples for teaching the AI scene filter (CleanStreamSceneTeaching),
     * the embeddings of a few pictures per moment and what the moment was. Never a
     * picture; the file's name and size only, never its link. True when accepted.
     */
    suspend fun teach(
        serverUrl: String,
        contentId: String,
        bags: List<TeachBag>,
        copy: CleanStreamCopy?,
    ): Boolean = withContext(Dispatchers.IO) {
        val id = URLEncoder.encode(contentId, "UTF-8").replace("%3A", ":")
        val list = org.json.JSONArray()
        bags.forEach { bag ->
            val frames = org.json.JSONArray()
            bag.frames.forEach { f ->
                val tiles = org.json.JSONArray()
                f.tiles.forEach { t ->
                    tiles.put(JSONObject().put("s", t.scale.toDouble())
                        .put("q", android.util.Base64.encodeToString(t.q, android.util.Base64.NO_WRAP)))
                }
                frames.put(JSONObject().put("t", f.positionMs).put("tiles", tiles))
            }
            list.put(JSONObject().put("label", bag.label).put("source", bag.source)
                .put("startMs", bag.startMs).put("endMs", bag.endMs).put("frames", frames))
        }
        val payload = JSONObject().put("bags", list)
        copy?.let { payload.put("copy", it.toJson()) }
        request("POST", "${serverUrl.trimEnd('/')}/api/teach/$id", payload.toString()) != null
    }

    /**
     * The starter add-ons the owner picked (see CleanStreamStarterAddons): an empty
     * list when there are none, null when the server couldn't be reached.
     */
    suspend fun fetchStarterAddons(serverUrl: String): List<StarterAddon>? = withContext(Dispatchers.IO) {
        val body = request("GET", "${serverUrl.trimEnd('/')}/api/starter-addons") ?: return@withContext null
        runCatching {
            val array = JSONObject(body).optJSONArray("addons") ?: return@runCatching emptyList<StarterAddon>()
            (0 until minOf(array.length(), 20)).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                StarterAddon(name = o.optString("name").ifBlank { url }.take(60), url = url)
            }
        }.getOrNull()
    }

    /** Small HTTP helper: returns the body for 2xx responses, otherwise null. */
    private fun request(method: String, url: String, jsonBody: String? = null): String? =
        requestWithStatus(method, url, jsonBody).second

    /**
     * Like [request], with the HTTP status as well (-1 when there was no
     * answer at all: no connection, a timeout or a bad address).
     */
    private fun requestWithStatus(method: String, url: String, jsonBody: String? = null): Pair<Int, String?> {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            Log.w(TAG, "Bad server address $url: ${e.message}")
            return -1 to null
        }
        return try {
            connection.requestMethod = method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
            // This install's random app ID: the contributor record follows the TV
            CleanStreamSettings.appId.takeIf { it.isNotBlank() }?.let {
                connection.setRequestProperty("X-CleanStream-Device", it)
            }
            // This TV's pass: it proved it runs the genuine app (CleanStreamDeviceProof)
            val sentPass = CleanStreamDeviceProof.addHeader(connection)
            CleanStreamDeviceProof.retryInBackgroundIfDue(CleanStreamSettings.current.serverUrl)
            // A trusted editor's marks, votes and timing count straight away on the server
            CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() }?.let {
                connection.setRequestProperty("X-CleanStream-Editor", it)
            }
            if (jsonBody != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            // The server no longer accepts this TV's pass: get a new one now
            CleanStreamDeviceProof.checkAnswer(connection, sentPass, CleanStreamSettings.current.serverUrl)
            if (code !in 200..299) code to null
            else code to connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "$method $url failed: ${e.message}")
            -1 to null
        } finally {
            connection.disconnect()
        }
    }

    private fun parseList(array: org.json.JSONArray?): List<CleanSkip> {
        if (array == null) return emptyList()
        val out = mutableListOf<CleanSkip>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val start = o.optLong("startMs", -1)
            val end = o.optLong("endMs", -1)
            if (start < 0 || end <= start) continue
            val ids = o.optJSONArray("sourceIds")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                ?: listOfNotNull(o.optString("id").takeIf { it.isNotBlank() })
            out += CleanSkip(
                startMs = start,
                endMs = end,
                channel = o.optString("channel", "both").ifBlank { "both" },
                label = o.optString("description").ifBlank { o.optString("category", "scene") },
                ids = ids,
                refId = o.optString("refId").takeIf { it.isNotBlank() && it != "null" },
                durationMs = o.optLong("durationMs", 0).takeIf { it > 0 },
                category = o.optString("category"),
                severity = o.optString("severity"),
                disputed = o.optBoolean("disputed", false),
                forChildren = o.optBoolean("forChildren", true),
            )
        }
        return out.sortedBy { it.startMs }
    }

    /** High strictness includes every severity; Low only "high" severity scenes. */
    internal fun meetsLevel(severity: String, level: CleanStreamLevel): Boolean {
        if (level.strictness == 0) return false
        val minimum = 4 - level.strictness
        return (severityRank[severity] ?: 0) >= minimum
    }

    /** Join overlapping or touching segments (within half a second). */
    internal fun merge(sorted: List<CleanSkip>): List<CleanSkip> {
        val out = mutableListOf<CleanSkip>()
        for (skip in sorted) {
            val last = out.lastOrNull()
            if (last != null && skip.startMs <= last.endMs + 500) {
                out[out.size - 1] = last.copy(
                    endMs = maxOf(last.endMs, skip.endMs),
                    channel = if (last.channel == skip.channel) last.channel else "both",
                    label = if (last.label == skip.label) last.label else "${last.label}, ${skip.label}",
                )
            } else {
                out += skip
            }
        }
        return out
    }
}
