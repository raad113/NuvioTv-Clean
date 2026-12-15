package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.ensureActive
import android.os.SystemClock
import androidx.media3.exoplayer.SeekParameters
import com.nuvio.tv.core.cleanstream.CleanSkip
import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.SubtitleProfanity
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.domain.model.Subtitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * NuvioTv-Clean: automatic skipping of flagged scenes.
 *
 * fetchCleanStreamSkips() runs whenever the player loads skip data for a title.
 * applyCleanStreamSkips() runs on every progress tick (about twice a second)
 * and either seeks past the current flagged scene or mutes it when the scene
 * is marked "audio" (e.g. strong language).
 */

/**
 * Start a Nuvio Clean background task in the player. Errors are caught and
 * recorded instead of closing the app: at worst the feature does not run for
 * this title, and playback carries on.
 */
internal fun PlayerRuntimeController.launchCleanStream(
    where: String,
    block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit,
): kotlinx.coroutines.Job = scope.launch {
    try {
        block()
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (error: Exception) {
        // Also in the sync report, so a step that stopped half-way shows why
        runCatching { cleanDiag("Error in $where: ${error.javaClass.simpleName}: ${error.message?.take(160)}") }
        com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled(where, error)
    }
}

/** Ignore a second jump this soon after the first, in case the player refuses the seek. */
private const val CLEAN_SEEK_GUARD_MS = 1_500L

/** Stop this long before the end of a scene: we land just after its end anyway. */
private const val CLEAN_END_MARGIN_MS = 300L

private const val CLEAN_NOTICE_MS = 5_000L
private const val CLEAN_START_NOTICE_MS = 6_000L

/** Extra quiet time around a subtitle line that contains strong language. */
private const val SUBTITLE_MUTE_PAD_MS = 250L

/** The "Skip" button appears this long before a flagged scene starts. */
private const val CLEAN_BUTTON_LEAD_MS = 10_000L

/** Time to cancel a ♥ mark before it is shared. */
private const val CLEAN_SHARE_DELAY_MS = 10_000L

/** Skip-interval type prefix for unconfirmed scenes; the rest of the type is the scene label. */
internal const val CLEANSTREAM_PROMPT_TYPE_PREFIX = "cleanstream:"
private const val CLEANSTREAM_PROVIDER_PREFIX = "cleanstream:"

/** Skip-interval type prefix for confirmed scenes shown as a button; the rest is the scene label. */
internal const val CLEANSTREAM_BUTTON_TYPE_PREFIX = "cleanstream-skip:"
private const val CLEANSTREAM_BUTTON_PROVIDER_PREFIX = "cleanstream-skip:"

/**
 * Load the CleanStream skip list for the current movie or episode.
 * Safe to call repeatedly: it only downloads again when the title changes.
 */
internal fun PlayerRuntimeController.fetchCleanStreamSkips(id: String?, season: Int?, episode: Int?) {
    val config = CleanStreamSettings.config(context).value
    val contentKey = cleanStreamContentId(id, season, episode)
    if (!config.enabled || contentKey == null) {
        cleanSkipsFetchJob?.cancel()
        cleanSkipsFetchJob = null
        cleanMissingSkipsPausePending = false
        cleanSkipsSource = com.nuvio.tv.core.cleanstream.SkipsSource.SERVER
        cleanSkips = emptyList()
        cleanPending = emptyList()
        cleanSkipsRaw = emptyList()
        cleanPendingRaw = emptyList()
        cleanSkipsKey = null
        useCleanStreamSharedAi(emptyList())
        cleanContentKey = null
        recomputeMergedSkipIntervals()
        return
    }
    val requestKey = "$contentKey|${config.serverUrl}|${config.levels.values.joinToString { it.key }}"
    if (requestKey == cleanSkipsKey) return
    commitPendingCleanStreamAnswer() // the previous title's answer, before its scenes are cleared
    cleanSkipsKey = requestKey
    cleanContentKey = contentKey
    cleanSkips = emptyList()
    cleanPending = emptyList()
    cleanSkipsRaw = emptyList()
    cleanPendingRaw = emptyList()
    cleanAlignKey = null
    useCleanStreamSharedAi(emptyList())
    cleanAlignJob?.cancel() // an alignment for the previous title must not land on this one
    cleanAlignJob = null
    cleanDisabledIds.clear()
    cleanUndo = null
    cleanReviewWatched.clear()
    cleanAskDone.clear()
    cleanAskAnswered.clear()
    synchronized(cleanDiagLines) { cleanDiagLines.clear() }
    cleanReviewed.clear()
    cleanReviewLastPos = null
    cleanReviewJob?.cancel()
    _uiState.update { it.copy(cleanReview = null) }
    // A ♥ start mark from the previous title must not become this title's scene
    cleanMarkStartMs = null
    cleanShareJob?.cancel()
    cleanShareJob = null
    _uiState.update { it.copy(cleanShareEndsAt = null) }
    _uiState.update { it.copy(cleanStreamMarking = false, cleanStreamMarkStartMs = null) }
    cleanSubtitleSourceKey = null
    cleanSubtitleMutes = emptyList()
    cleanEmbeddedMutesStream = null
    cleanAiHintsPausedNoted = false
    cleanAiSamePictures = 0
    cleanAiBodyChecks = 0
    cleanAiBodyCleared = 0
    cleanAiHardwareDrops = false
    cleanEmbeddedMutes = emptyList()
    releaseCleanStreamMute()
    // Each new film starts with muting on again
    _uiState.update { it.copy(cleanMuteOff = false) }
    cleanHintsStarted = false

    cleanSkipsSource = com.nuvio.tv.core.cleanstream.SkipsSource.SERVER
    cleanMissingSkipsPausePending = false
    cleanPausedForMissingSkips = false
    cleanSkipsFetchJob?.cancel()

    cleanSkipsFetchJob = launchCleanStream("cleanstream") {
        var result = loadCleanStreamSkips(contentKey, config)
        // The viewer may have moved to another title while this was loading
        if (cleanSkipsKey != requestKey) return@launchCleanStream
        useCleanStreamSkips(contentKey, result)
        showCleanStreamLoadNotice(contentKey, result)

        // The server could not be reached: try again a few times in the background,
        // so the skips start working as soon as the connection is back
        for (wait in com.nuvio.tv.core.cleanstream.CleanStreamRules.RETRY_DELAYS_MS) {
            if (result.source == com.nuvio.tv.core.cleanstream.SkipsSource.SERVER) break
            delay(wait)
            if (cleanSkipsKey != requestKey) return@launchCleanStream
            val again = loadCleanStreamSkips(contentKey, config)
            if (cleanSkipsKey != requestKey) return@launchCleanStream
            if (again.source == com.nuvio.tv.core.cleanstream.SkipsSource.FAILED) {
                cleanDiag("Skips: still could not load them (${again.failure})")
                continue
            }
            if (again.source == com.nuvio.tv.core.cleanstream.SkipsSource.SAVED &&
                result.source == com.nuvio.tv.core.cleanstream.SkipsSource.SAVED) continue
            result = again
            useCleanStreamSkips(contentKey, result)
            cleanMissingSkipsPausePending = false
            val total = result.skips.size + result.pending.size
            val saved = result.source == com.nuvio.tv.core.cleanstream.SkipsSource.SAVED
            showCleanStreamNotice(durationMs = CLEAN_START_NOTICE_MS, important = true, text = when {
                saved -> com.nuvio.tv.core.cleanstream.CleanText.t(
                    "Nuvio Clean · Offline · Using the skips saved on this TV (${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)})",
                    "نوفيو كلين · بدون اتصال · يستخدم التخطي المحفوظ على هذا التلفاز (${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)})",
                )
                cleanPausedForMissingSkips && !_uiState.value.isPlaying -> com.nuvio.tv.core.cleanstream.CleanText.t(
                    "Nuvio Clean · Skips loaded (${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)}). Press Play to continue.",
                    "نوفيو كلين · تم تحميل التخطي (${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)}). اضغط تشغيل للمتابعة.",
                )
                else -> com.nuvio.tv.core.cleanstream.CleanText.t(
                    "Nuvio Clean · Skips loaded · ${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)}",
                    "نوفيو كلين · تم تحميل التخطي · ${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)}",
                )
            })
        }
    }
}

/** Ask the server for a title's skips, falling back to the copy saved on this TV. */
private suspend fun PlayerRuntimeController.loadCleanStreamSkips(
    contentKey: String,
    config: com.nuvio.tv.core.cleanstream.CleanStreamConfig,
): com.nuvio.tv.core.cleanstream.CleanStreamSkips {
    val result = withTimeoutOrNull(20_000L) { CleanStreamClient.fetchSkips(contentKey, config) }
        ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            CleanStreamClient.savedCopy(contentKey, config, "server too slow")
        }
        ?: com.nuvio.tv.core.cleanstream.CleanStreamSkips(
            source = com.nuvio.tv.core.cleanstream.SkipsSource.FAILED,
            failure = "server too slow",
        )
    cleanDiag(when (result.source) {
        com.nuvio.tv.core.cleanstream.SkipsSource.SERVER ->
            "Skips: loaded from the server (${result.skips.size} confirmed, ${result.pending.size} unconfirmed)"
        com.nuvio.tv.core.cleanstream.SkipsSource.SAVED ->
            "Skips: server not reached (${result.failure}), using the copy saved on this TV " +
                "${result.savedAtMs?.let { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(it)) }}"
        com.nuvio.tv.core.cleanstream.SkipsSource.FAILED ->
            "Skips: could not load them (${result.failure}), nothing saved on this TV: nothing will be skipped"
    })
    return result
}

/** Put a title's skips to use (until they are lined up with this copy). */
private fun PlayerRuntimeController.useCleanStreamSkips(
    contentKey: String,
    result: com.nuvio.tv.core.cleanstream.CleanStreamSkips,
) {
    cleanSkipsSource = result.source
    // Editors' "Test the AI alone": as if nobody had marked this film (word mutes stay)
    val aiAlone = CleanStreamSettings.current.cleanAiAlone()
    val skips = if (aiAlone) result.skips.filter { it.channel == "audio" } else result.skips
    val pendingScenes = if (aiAlone) result.pending.filter { it.channel == "audio" } else result.pending
    if (aiAlone) cleanDiag("Test the AI alone: ${result.skips.size + result.pending.size - skips.size - pendingScenes.size} marked scene(s) left out, only the AI hides scenes")
    // Used as they are until they are lined up with this copy (maybeAlignCleanStreamSkips)
    cleanSkipsRaw = skips
    cleanPendingRaw = pendingScenes
    // Until the alignment has finished (it needs this copy's subtitles, which take a
    // little while), scenes without a fingerprint are moved by the shift learned the
    // last time this copy played, or else by the timing fix others shared
    val early = cleanStreamProvisionalShift(contentKey, result.corrections)
    cleanSkips = skips.map { it.shiftedIfUnplaced(early) }
    cleanPending = pendingScenes.map { it.shiftedIfUnplaced(early) }
    if (early != null) cleanDiag("Before alignment: scenes without a fingerprint moved ${early / 100 / 10.0} s (learned or shared)")
    cleanCorrections = result.corrections
    cleanAnchors = result.anchors
    cleanMatchedCorrectionMs = null
    cleanAlignKey = null
    // Scenes other TVs' AI found, lined up with this copy and blurred (or skipped on children's profiles)
    useCleanStreamSharedAi(result.aiScenes)
    recomputeMergedSkipIntervals()
}

/**
 * The notice when a title starts: how many scenes, or a clear warning when
 * the skips could not be loaded (never the same text as "no scenes").
 * Children's profiles are also paused when nothing could be loaded.
 */
private fun PlayerRuntimeController.showCleanStreamLoadNotice(
    contentKey: String,
    result: com.nuvio.tv.core.cleanstream.CleanStreamSkips,
) {
    val buttons = CleanStreamSettings.current.skipWithButton
    if (com.nuvio.tv.core.cleanstream.CleanStreamRules.pauseForMissingSkips(result.source, skipsByThemselves = !buttons)) {
        // Paused on the next progress tick, once the video is really playing
        cleanMissingSkipsPausePending = true
    }
    // Once per title (not after a reload, e.g. when a shared scene was just saved),
    // with a hint on how to mark a scene that was missed (hold OK on any remote).
    // A failure is always shown.
    if (cleanStartNoticeKey == contentKey && result.source == com.nuvio.tv.core.cleanstream.SkipsSource.SERVER) return
    cleanStartNoticeKey = contentKey
    val total = result.skips.size + result.pending.size
    val text = when {
        result.source == com.nuvio.tv.core.cleanstream.SkipsSource.FAILED && !buttons -> com.nuvio.tv.core.cleanstream.CleanText.t(
            "Nuvio Clean couldn't reach the skip server. Scenes won't be skipped. Paused: press Play to watch anyway.",
            "تعذر على نوفيو كلين الوصول إلى خادم التخطي. لن يتم تخطي المشاهد. تم الإيقاف المؤقت: اضغط تشغيل للمشاهدة على أي حال.",
        )
        result.source == com.nuvio.tv.core.cleanstream.SkipsSource.FAILED -> com.nuvio.tv.core.cleanstream.CleanText.t(
            "Nuvio Clean couldn't load the skips. Scenes won't be skipped. Trying again…",
            "تعذر على نوفيو كلين تحميل التخطي. لن يتم تخطي المشاهد. جارٍ إعادة المحاولة…",
        )
        result.source == com.nuvio.tv.core.cleanstream.SkipsSource.SAVED -> com.nuvio.tv.core.cleanstream.CleanText.t(
            "Nuvio Clean · Offline · Using the skips saved on this TV (${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)})",
            "نوفيو كلين · بدون اتصال · يستخدم التخطي المحفوظ على هذا التلفاز (${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)})",
        )
        total > 0 && buttons -> com.nuvio.tv.core.cleanstream.CleanText.t(
            "Nuvio Clean · ${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)} · Hold OK to mark a missed scene",
            "نوفيو كلين · ${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)} · اضغط مطولاً على OK لتحديد مشهد فات",
        )
        total > 0 -> com.nuvio.tv.core.cleanstream.CleanText.t(
            "Nuvio Clean · ${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)} will be skipped",
            "نوفيو كلين · سيتم تخطي ${com.nuvio.tv.core.cleanstream.CleanText.scenes(total)}",
        )
        else -> com.nuvio.tv.core.cleanstream.CleanText.t(
            "Nuvio Clean · Hold OK to mark a scene",
            "نوفيو كلين · اضغط مطولاً على OK لتحديد مشهد",
        )
    }
    val warning = result.source != com.nuvio.tv.core.cleanstream.SkipsSource.SERVER
    showCleanStreamNotice(durationMs = if (warning) 12_000L else CLEAN_START_NOTICE_MS, important = true, text = text)
}

/**
 * The id the CleanStream server uses: tt1234567 for movies and
 * tt1234567:season:episode for episodes.
 */
private fun PlayerRuntimeController.cleanStreamContentId(id: String?, season: Int?, episode: Int?): String? {
    val videoId = currentVideoId?.takeIf { it.isNotBlank() }
    val isMovie = contentType.equals("movie", ignoreCase = true)

    val imdbId = listOfNotNull(videoId, id)
        .firstNotNullOfOrNull { candidate -> candidate.substringBefore(':').takeIf { it.matches(Regex("tt\\d+")) } }
        ?: id?.let { metaId ->
            contentType?.let { type -> metaRepository.getCachedMeta(type, metaId)?.imdbId }
        }?.takeIf { it.matches(Regex("tt\\d+")) }
        ?: return null

    if (isMovie) return imdbId
    if (season == null || episode == null) return null
    return "$imdbId:$season:$episode"
}

/**
 * Called on each progress tick with the current position in milliseconds.
 */
internal fun PlayerRuntimeController.applyCleanStreamSkips(positionMs: Long) {
    // Runs inside the player's progress loop: an error here must never close the app
    try {
        // A children's profile whose skips could not be loaded: pause once, so a
        // grown-up decides whether to watch without skipping (by pressing Play)
        if (cleanMissingSkipsPausePending && positionMs > 0 && _uiState.value.isPlaying && !isPartyControlLocked) {
            cleanMissingSkipsPausePending = false
            cleanPausedForMissingSkips = true
            setPlaybackPaused(true)
            cleanDiag("Skips: paused this children's profile because nothing could be loaded")
        }
        applyCleanStreamSkipsUnsafe(positionMs)
    } catch (error: Exception) {
        com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled("cleanstream tick", error)
    }
}

private fun PlayerRuntimeController.applyCleanStreamSkipsUnsafe(positionMs: Long) {
    // How smoothly the video plays, for the sync report
    trackCleanStreamPlaybackHealth()
    // Make sure an "Arabic" subtitle really is Arabic (works whatever Nuvio Clean's settings)
    checkShownSubtitleLanguage()
    val config = CleanStreamSettings.current
    // The mute button: on adults' profiles only (a child can't switch the muting off)
    val muteButton = config.enabled && config.skipWithButton
    if (_uiState.value.cleanMuteButton != muteButton) _uiState.update { it.copy(cleanMuteButton = muteButton) }
    refreshCleanStreamSubtitleMutes(config)
    refreshCleanStreamEmbeddedMutes(config)
    maybeAlignCleanStreamSkips()
    if (!config.enabled) {
        releaseCleanStreamMute()
        stopCleanStreamAiScenes()
        return
    }
    refreshCleanStreamAiMutes()
    maybeFindCleanStreamHints(positionMs)
    checkCleanStreamFinish(positionMs)
    checkCleanStreamAiHints(positionMs)
    // AI scenes read ahead of the screen: nudity blurred, kissing/sex skipped or asked
    checkCleanStreamAiScenes(positionMs)
    // Validation mode (editors, adults' profiles): nothing is skipped, every scene gets the card
    val validating = config.cleanValidating()
    if (_uiState.value.cleanValidation != validating) _uiState.update { it.copy(cleanValidation = validating) }
    // The scene card, for the kinds this profile chose "Ask" for in "What to skip"
    if (config.askKinds.isNotEmpty() || config.skipWithButton) trackCleanStreamAsk(positionMs, config.offsetMs)
    // Timing adjustment and safety margin from settings
    // Profiles that skip by themselves (e.g. children's) also skip unconfirmed scenes,
    // so they stay protected while the data is being checked. Unconfirmed word mutes apply
    // on every profile (muting a word costs nothing if it was marked wrongly)
    // Kinds set to "Skip" are skipped by themselves on every profile (unconfirmed ones
    // too, as on children's profiles); kinds set to "Ask" are left to the scene card
    val candidates = com.nuvio.tv.core.cleanstream.CleanStreamRules.candidates(
        skipsByThemselves = true,
        confirmed = cleanSkips,
        pending = cleanPending + cleanAiSceneSkips(forActions = true),
    ).filterNot {
        (validating && it.channel != "audio") ||
            com.nuvio.tv.core.cleanstream.CleanStreamRules.asks(it, config.askKinds, config.skipWithButton)
    }
    val active: CleanSkip? = com.nuvio.tv.core.cleanstream.CleanStreamRules.activeScene(
        positionMs = positionMs,
        candidates = candidates,
        offsetMs = config.offsetMs,
        marginMs = config.marginMs,
        endMarginMs = CLEAN_END_MARGIN_MS,
        isDisabled = { isCleanSkipDisabled(it) },
    )

    // Strong language found in the subtitles (already at on-screen times, delay included)
    val subtitleMute: CleanSkip? = if (config.subtitleMuteEnabled) {
        cleanSubtitleMutes.firstOrNull {
            positionMs >= it.startMs - SUBTITLE_MUTE_PAD_MS &&
                positionMs < it.endMs + SUBTITLE_MUTE_PAD_MS
        } ?: cleanEmbeddedMutes.firstOrNull { // or in the video's own subtitles
            positionMs >= it.startMs - SUBTITLE_MUTE_PAD_MS &&
                positionMs < it.endMs + SUBTITLE_MUTE_PAD_MS
        } ?: cleanAiMuteAt(positionMs) // or a swear word the speech sync heard in the audio
    } else null

    // A word mute from the skip data, looked up on its own: a scene shown on the
    // scene card at the same moment must not stop the word from being muted
    val dataMute: CleanSkip? = com.nuvio.tv.core.cleanstream.CleanStreamRules.activeMute(
        positionMs = positionMs,
        candidates = candidates,
        offsetMs = config.offsetMs,
        marginMs = config.marginMs,
        endMarginMs = CLEAN_END_MARGIN_MS,
        isDisabled = { isCleanSkipDisabled(it) },
    )

    val muteTarget: CleanSkip? = when {
        // Switched off with the mute button for this film (adults' profiles)
        _uiState.value.cleanMuteOff && config.skipWithButton -> null
        dataMute != null -> dataMute
        subtitleMute != null -> subtitleMute
        else -> null
    }
    val muteKey = muteTarget?.let { if (it === subtitleMute) "sub-${it.key}" else it.key }

    // Leaving a muted stretch: turn the sound back on
    if (cleanMutedKey != null && muteKey != cleanMutedKey) {
        releaseCleanStreamMute()
    }
    if (muteTarget != null && cleanMutedKey == null) {
        // With audio passed straight to a soundbar/receiver the app cannot change the volume
        if (!isUsingMpvEngine() && isAudioOutputBypassing && !cleanPassthroughNoticeShown) {
            cleanPassthroughNoticeShown = true
            showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t(
                "Muting doesn't work while audio is passed through to your sound system. Turn off passthrough in audio settings to use it.",
                "الكتم لا يعمل أثناء تمرير الصوت إلى نظام الصوت. أوقف التمرير (Passthrough) من إعدادات الصوت.",
            ))
        }
        setCleanStreamMuted(true)
        cleanMutedKey = muteKey
        // Subtitle mutes are short and frequent, so they stay silent
        if (muteTarget !== subtitleMute) showCleanStreamNotice(com.nuvio.tv.core.cleanstream.CleanText.t("Muted: language", "كتم: ألفاظ"))
    }

    if (active == null || active.channel == "audio") return
    // In a watch party only the host controls playback (muting above still applies)
    if (isPartyControlLocked) return
    // (Scenes the card asks about are not among the candidates, see above)

    val now = SystemClock.elapsedRealtime()
    if (now - cleanLastSeekAt < CLEAN_SEEK_GUARD_MS) return
    cleanLastSeekAt = now

    // Past this scene and any scene that starts where it ends
    val target = com.nuvio.tv.core.cleanstream.CleanStreamRules.skipTargetThrough(
        scene = active,
        candidates = candidates,
        offsetMs = config.offsetMs,
        marginMs = config.marginMs,
        endMarginMs = CLEAN_END_MARGIN_MS,
        durationMs = currentPlaybackDurationMs(),
        isDisabled = { isCleanSkipDisabled(it) },
    )
    seekPlaybackTo(target, SeekParameters.EXACT, exact = true)
    scheduleProgressSyncAfterSeek()
    // Profiles that skip by themselves are for children: no "Go back", nothing to report
    showCleanStreamNotice(com.nuvio.tv.core.cleanstream.CleanText.t("Skipped a scene", "تم تخطي مشهد"))
}

/**
 * Load (or reload) the strong-language mutes when subtitle muting is on for
 * this profile and the subtitle in use changes. Uses the selected add-on
 * subtitle, otherwise an English one, otherwise an Arabic one.
 */
private fun PlayerRuntimeController.refreshCleanStreamSubtitleMutes(config: com.nuvio.tv.core.cleanstream.CleanStreamConfig) {
    if (!config.enabled || !config.subtitleMuteEnabled) {
        if (cleanSubtitleSourceKey != null) {
            cleanSubtitleSourceKey = null
            cleanSubtitleMutes = emptyList()
        }
        return
    }
    val state = _uiState.value
    // The subtitle being watched (shown, so its timing is right once synced) and,
    // when that is not English, an English one for the words actually spoken
    val shown = state.selectedAddonSubtitle
    val english = cleanEnglishSubtitle()?.takeIf { it.url != shown?.url }
    if (shown == null && english == null) {
        // NuvioTv-Clean: said once, so the sync report shows why only the video's own subtitles are used
        if (cleanSubtitleSourceKey != "none|$currentStreamUrl") {
            cleanSubtitleSourceKey = "none|$currentStreamUrl"
            cleanDiag("Mutes: no add-on subtitle shown and no English subtitle found online; using the video's own subtitles")
        }
        return
    }
    val sync = shown?.let { cleanSubtitleSync(it.url) }
    // The subtitle delay is part of the key: mutes are stored at the times they happen on screen
    // ...and this copy's timing once known (read by the skip alignment), so the English
    // words are placed again as soon as it is there
    val localKey = cleanLocalRef?.let { "${it.kind}${it.cues.size}" }
    val key = "${shown?.url}|${english?.url}|${config.customMuteWords}|${sync?.first}|$currentStreamUrl|${state.subtitleDelayMs}|$localKey"
    val shownDelayMs = state.subtitleDelayMs.toLong()
    if (key == cleanSubtitleSourceKey) return
    val sameVideo = cleanSubtitleSourceKey?.contains("|$currentStreamUrl|") == true
    cleanSubtitleSourceKey = key
    // NuvioTv-Clean: the mutes in use stay until the new ones are ready. Clearing them here
    // left only the shown subtitle's few words while the English ones were lined up again
    // (45 mutes fell to 3 after a subtitle change; December 2026)
    val previousMutes = if (sameVideo) cleanSubtitleMutes else emptyList()
    if (!sameVideo) cleanSubtitleMutes = emptyList()

    // One at a time (December 2026: runs piled up every few seconds while the English words were
    // lined up, all working at once, and the film dropped pictures). A new run waits for the one
    // working to finish, and only the newest waiting run goes on.
    val previousRun = cleanMuteJob
    cleanMuteJob = launchCleanStream("subtitle mutes") {
        previousRun?.join()
        if (cleanSubtitleSourceKey != key) return@launchCleanStream
        val words = config.customMuteWords
        val mutes = mutableListOf<CleanSkip>()

        // 1. Words in the subtitle being watched, at its (synced) times plus the viewer's delay
        if (shown != null) {
            val raw = SubtitleProfanity.loadMutes(shown.url, shown.headers, words)
            val map = sync?.second
            mutes += raw.mapNotNull { m ->
                val start = (if (map == null) m.startMs else map(m.startMs) ?: return@mapNotNull null) + shownDelayMs
                val mappedEnd = if (map == null) m.endMs else map(m.endMs)
                val end = ((mappedEnd ?: (start - shownDelayMs + (m.endMs - m.startMs))) + shownDelayMs).coerceAtLeast(start + 200)
                m.copy(startMs = start, endMs = end)
            }
        }
        if (cleanSubtitleSourceKey != key) return@launchCleanStream
        cleanDiag("Mutes: ${mutes.size} from the shown subtitle${shown?.let { " (${it.lang}, synced: ${sync != null}, delay $shownDelayMs ms)" } ?: " (none shown)"}${cleanMuteLengthNote(mutes)}")
        // Until the English words are placed again, keep the earlier ones the new list doesn't cover
        cleanSubtitleMutes = (mutes + previousMutes.filter { p -> mutes.none { it.startMs - 1_000 <= p.endMs && p.startMs <= it.endMs + 1_000 } })
            .sortedBy { it.startMs }

        // 2. Words in the English subtitle, lined up with this copy. Its file may be
        //    timed for another release, so its times are never used as they are.
        if (english == null) cleanDiag("Mutes: no English subtitle yet")
        if (english != null) {
            // The skip alignment usually has this file already
            val cues = cleanAnchorCues.takeIf { cleanAnchorCuesKey == english.url && it.isNotEmpty() }
                ?: SubtitleProfanity.loadCues(english.url, english.headers)
            val found = SubtitleProfanity.findMutes(cues, words)
            cleanDiag("Mutes: English subtitle ${english.lang}, ${cues.size} lines, ${found.size} with swear words")
            if (found.isNotEmpty()) {
                // This copy's real timing: built-in subtitles, or the watched subtitle once synced
                // (already read by the skip alignment, or read now with a time limit)
                val local = cleanLocalRef ?: withTimeoutOrNull(30_000L) { cleanStreamLocalTimeline() }
                val englishRef = cues.map { it.startMs to it.endMs }.sortedBy { it.first }.distinct()
                    .takeIf { it.size >= com.nuvio.tv.core.cleanstream.TimingRef.MIN_CUES }
                    ?.let { com.nuvio.tv.core.cleanstream.TimingRef("subtitle", null, it) }
                cleanDiag("Mutes: ${found.size} words in the English subtitle (${english.lang}); this copy ${local?.let { "${it.kind}, ${it.cues.size} lines" } ?: "has no fingerprint"}")
                if (local == null || englishRef == null) {
                    if (!cleanMuteNoticeShown) {
                        cleanMuteNoticeShown = true
                        showCleanStreamNotice("To mute swear words at the right moments, turn on a subtitle.")
                    }
                } else {
                    var usedWholeFilm = false
                    val placed = withContext(com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.autoSyncDispatcher) {
                        // When the lines near a word don't line up (a built-in subtitle in another
                        // language splits lines differently), one shift for the whole film is used
                        val wholeFilm by lazy { CleanStreamAligner.wholeFilmTransform(local, englishRef) }
                        // Lines close together share one match, to save work
                        var last: Pair<Long, CleanStreamAligner.Transform?>? = null
                        found.mapNotNull { m ->
                            ensureActive()
                            val transform = last?.takeIf { abs(it.first - m.startMs) <= 60_000L }?.second
                                ?: CleanStreamAligner.transformAt(local, englishRef, m.startMs).also { last = m.startMs to it }
                                ?: wholeFilm?.also { usedWholeFilm = true }
                                ?: return@mapNotNull null
                            val start = transform.map(m.startMs)
                            m.copy(startMs = start, endMs = transform.map(m.endMs).coerceAtLeast(start + 200))
                        }
                    }
                    // Keep the watched subtitle's own mutes; add English ones that are not already covered
                    val extra = placed.filter { e -> mutes.none { it.startMs - 1_000 <= e.endMs && e.startMs <= it.endMs + 1_000 } }
                    cleanDiag("Mutes: ${placed.size} of ${found.size} English words lined up${if (usedWholeFilm) " (some by the whole-film shift)" else ""} (first at ${placed.take(3).joinToString { formatDiagTime(it.startMs) }}), ${extra.size} added${cleanMuteLengthNote(placed)}")
                    mutes += extra
                }
            }
        }
        // Keep the result unless the subtitles themselves changed meanwhile (a newer run
        // for only a refined sync will replace it with the same words, better placed)
        val sameSubtitles = "${shown?.url}|${english?.url}|"
        if (cleanSubtitleSourceKey?.startsWith(sameSubtitles) == true) cleanSubtitleMutes = mutes.sortedBy { it.startMs }
    }
}

/**
 * The English subtitle used for timing and muting, never shown: one the add-ons
 * returned (even if hidden by "show only preferred languages"), else one fetched
 * in the background. Starts that fetch the first time none is found.
 */
internal fun PlayerRuntimeController.cleanEnglishSubtitle(): Subtitle? {
    // Of the English subtitles from the add-ons, the one made for the video's release:
    // timed like the video, so lining it up needs no frame-rate conversion
    val english = (_uiState.value.addonSubtitles + cleanAllAddonSubtitles).distinctBy { it.url }
        .filter { pickEnglishSubtitle(listOf(it)) != null }
    releaseMatchedSubtitle(english)?.let { return it }
    val key = cleanContentKey ?: return null
    if (cleanFallbackEnglishKey == key) return cleanFallbackEnglish
    cleanFallbackEnglishKey = key
    cleanFallbackEnglish = null
    launchCleanStream("cleanstream english") {
        val found = CleanStreamClient.fetchEnglishSubtitle(key)
        if (cleanFallbackEnglishKey == key) cleanFallbackEnglish = found
    }
    return null
}

/** An English subtitle from the subtitle add-ons, for the words actually spoken. */
internal fun pickEnglishSubtitle(subtitles: List<Subtitle>): Subtitle? = subtitles.firstOrNull { sub ->
    sub.lang.trim().lowercase().let { lang ->
        setOf("en", "eng", "english").any { lang == it || lang.startsWith("$it-") || lang.startsWith("$it ") }
    }
}

/**
 * NuvioTv-Clean: the mute button in the player controls (the owner's request, December 2026):
 * switches Nuvio Clean's word muting off or on again for this film. Adults' profiles only.
 */
internal fun PlayerRuntimeController.toggleCleanStreamMute() {
    if (!CleanStreamSettings.current.skipWithButton) return
    val off = !_uiState.value.cleanMuteOff
    _uiState.update { it.copy(cleanMuteOff = off) }
    if (off) releaseCleanStreamMute()
    cleanDiag(if (off) "Muting switched off with the mute button" else "Muting switched on again with the mute button")
    showCleanStreamNotice(text = if (off) com.nuvio.tv.core.cleanstream.CleanText.t(
        "Muting off for this film",
        "الكتم متوقف لهذا الفيلم",
    ) else com.nuvio.tv.core.cleanstream.CleanText.t(
        "Muting on",
        "الكتم يعمل",
    ))
}

internal fun PlayerRuntimeController.releaseCleanStreamMute() {
    if (cleanMutedKey == null) return
    cleanMutedKey = null
    setCleanStreamMuted(false)
}

private fun PlayerRuntimeController.setCleanStreamMuted(muted: Boolean) {
    if (isUsingMpvEngine()) {
        mpvView?.setCleanStreamMuted(muted)
    } else {
        _exoPlayer?.volume = if (muted) 0f else 1f
    }
}

/** Reuses the small "Source: ..." pill that the player already shows. */
internal fun PlayerRuntimeController.showCleanStreamNotice(
    text: String,
    durationMs: Long = CLEAN_NOTICE_MS,
    /** Important messages (results, warnings) are not replaced by minor ones while showing. */
    important: Boolean = false,
) {
    val now = SystemClock.elapsedRealtime()
    if (!important && now < cleanImportantNoticeUntil) return
    if (important) cleanImportantNoticeUntil = now + durationMs
    hideStreamSourceIndicatorJob?.cancel()
    _uiState.update { it.copy(showStreamSourceIndicator = true, streamSourceIndicatorText = text) }
    hideStreamSourceIndicatorJob = launchCleanStream("cleanstream") {
        delay(durationMs)
        _uiState.update { it.copy(showStreamSourceIndicator = false) }
    }
}

/* ------------------------------------------------------------------ */
/* Unconfirmed scenes: offered as a "Skip" button                      */
/* ------------------------------------------------------------------ */

/**
 * Other viewers' unconfirmed marks as skip intervals. They use a type that
 * Nuvio never auto-skips, so the viewer sees "Skip <scene> (unconfirmed)"
 * and decides with the remote. Pressing it confirms the scene.
 */
internal fun PlayerRuntimeController.cleanStreamPendingIntervals(): List<SkipInterval> =
    try {
        cleanStreamPendingIntervalsUnsafe()
    } catch (error: Exception) {
        com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled("cleanstream intervals", error)
        emptyList()
    }

private fun PlayerRuntimeController.cleanStreamPendingIntervalsUnsafe(): List<SkipInterval> {
    val config = CleanStreamSettings.current
    if (!config.enabled) return emptyList()
    // Confirmed scenes as a "Skip <scene>" button, for profiles that prefer to press it
    // Every scene is now handled by the scene card (see trackCleanStreamAsk)
    val buttons = emptyList<SkipInterval>()
    // Unconfirmed scenes get a "Skip (unconfirmed)" button only on profiles that skip
    // with a button; other profiles skip them by themselves
    // (now asked with the Skip / Confirm / Not a scene panel, see trackCleanStreamAsk)
    val prompts = emptyList<CleanSkip>()
    return buttons + cleanStreamUndoIntervals() + prompts.mapNotNull { p ->
        val id = p.ids.firstOrNull() ?: return@mapNotNull null
        SkipInterval(
            startTime = (p.startMs + config.offsetMs).coerceAtLeast(0L) / 1000.0,
            endTime = (p.endMs + config.offsetMs) / 1000.0,
            type = CLEANSTREAM_PROMPT_TYPE_PREFIX + p.label,
            provider = CLEANSTREAM_PROVIDER_PREFIX + id,
        )
    }
}

/**
 * The viewer pressed "Skip <scene>" on a confirmed scene: as after an automatic
 * skip, offer "Wrong skip? Go back" for a few seconds, so a wrong scene can be
 * reported with the Skip button too.
 */
internal fun PlayerRuntimeController.onCleanStreamButtonSkipped(interval: SkipInterval, landingMs: Long) {
    if (!interval.provider.startsWith(CLEANSTREAM_BUTTON_PROVIDER_PREFIX)) return
    val key = interval.provider.removePrefix(CLEANSTREAM_BUTTON_PROVIDER_PREFIX)
    val skip = cleanSkips.firstOrNull { it.key == key } ?: return
    offerCleanStreamUndo(skip, landingMs)
}

/** The viewer pressed "Skip" on an unconfirmed scene: confirm it on the server. */
internal fun PlayerRuntimeController.onCleanStreamPromptSkipped(interval: SkipInterval) {
    if (!interval.provider.startsWith(CLEANSTREAM_PROVIDER_PREFIX)) return
    val segmentId = interval.provider.removePrefix(CLEANSTREAM_PROVIDER_PREFIX)
    val contentKey = cleanContentKey ?: return
    val config = CleanStreamSettings.current
    val serverUrl = config.serverUrl
    // Where it played on this copy, sent with this copy's fingerprint
    val placed = cleanPending.firstOrNull { it.ids.contains(segmentId) }
        ?.let { (it.startMs + config.offsetMs) to (it.endMs + config.offsetMs) }
    // Do not offer the same scene again in this session
    cleanPending = cleanPending.filterNot { it.ids.contains(segmentId) }
    recomputeMergedSkipIntervals()
    launchCleanStream("cleanstream") {
        // Our copy's fingerprint lets this skip be lined up on other copies too
        val ref = withTimeoutOrNull(15_000L) { cleanStreamLocalTimeline() }
        CleanStreamClient.vote(serverUrl, contentKey, segmentId, up = true, ref = ref, placed = placed, copy = cleanStreamCopy())
    }
    showCleanStreamNotice("Thanks, you confirmed this scene")
}

/* ------------------------------------------------------------------ */
/* ♥ button: one press at the start, one at the end                    */
/* ------------------------------------------------------------------ */

/**
 * First press: remember the start. Second press: share the scene as
 * kissing / sexual content after a short delay. A third press during the
 * delay cancels.
 */
internal fun PlayerRuntimeController.toggleCleanStreamMark() {
    val contentKey = cleanContentKey
    val config = CleanStreamSettings.current
    if (contentKey == null || !config.enabled) {
        showCleanStreamNotice("Scene marking is not available for this video")
        return
    }

    // Third press: cancel a share that is waiting
    cleanShareJob?.let { job ->
        if (job.isActive) {
            job.cancel()
            cleanShareJob = null
            cleanPendingMark = null
            _uiState.update { it.copy(cleanShareEndsAt = null) }
            showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t("Cancelled. Nothing was shared.", "أُلغي. لم يُرسل شيء."))
            return
        }
    }

    val position = currentPlaybackPositionMs() ?: return
    val start = cleanMarkStartMs

    if (start == null) {
        cleanMarkStartMs = position
        _uiState.update { it.copy(cleanStreamMarking = true, cleanStreamMarkStartMs = position) }
        showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t("Scene start marked. When it ends, press OK.", "تم تحديد بداية المشهد. عند نهايته اضغط OK."))
        return
    }

    cleanMarkStartMs = null
    _uiState.update { it.copy(cleanStreamMarking = false, cleanStreamMarkStartMs = null) }
    // Store times as they are in the reference copy (remove the local timing adjustment)
    val span = com.nuvio.tv.core.cleanstream.CleanStreamRules.markedSpan(start, position, config.offsetMs)
    if (span == null) {
        showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t("Too short, nothing saved.", "قصير جداً، لم يُحفظ شيء."))
        return
    }
    // Ask what kind of scene it was; "Kissing" is sent if nothing is chosen in time
    cleanPendingMark = span
    _uiState.update { it.copy(cleanShareEndsAt = SystemClock.elapsedRealtime() + CLEAN_SHARE_DELAY_MS) }
    // Kissing unless the mark was started from an AI card (then the kind the AI saw)
    val defaultKind = cleanMarkDefaultKind
    cleanMarkDefaultKind = CleanStreamMarkKind.KISSING
    cleanShareJob = launchCleanStream("cleanstream") {
        delay(CLEAN_SHARE_DELAY_MS)
        cleanShareJob = null
        chooseCleanStreamMark(defaultKind)
    }
}

/** The kinds of scene a viewer can mark, as stored on the server. */
enum class CleanStreamMarkKind(val category: String, val severity: String, val comment: String, val channel: String) {
    KISSING("sex", "low", "Kissing (marked on TV)", "both"),
    NUDITY("nudity", "medium", "Nudity (marked on TV)", "both"),
    SEX("sex", "high", "Sexual scene (marked on TV)", "both"),
    VIOLENCE("violence", "medium", "Violence (marked on TV)", "both"),
    LANGUAGE("language", "medium", "Strong language (marked on TV)", "audio"),
}

/** The viewer chose what the marked scene was ([kind]), or cancelled (null). */
internal fun PlayerRuntimeController.chooseCleanStreamMark(kind: CleanStreamMarkKind?) {
    val mark = cleanPendingMark ?: return
    cleanPendingMark = null
    cleanShareJob?.let { if (it.isActive) it.cancel() }
    cleanShareJob = null
    _uiState.update { it.copy(cleanShareEndsAt = null) }
    if (kind == null) {
        showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t("Cancelled. Nothing was shared.", "أُلغي. لم يُرسل شيء."))
        return
    }
    val contentKey = cleanContentKey ?: return
    val config = CleanStreamSettings.current
    // An editor's mark also teaches the AI (on-screen times; kissing, nudity and sex only)
    com.nuvio.tv.core.cleanstream.CleanStreamSceneTeaching.labelFor(kind.category, kind.severity)?.let { label ->
        teachCleanStream(label, "mark", mark.first + config.offsetMs, mark.second + config.offsetMs)
    }
    launchCleanStream("cleanstream") {
        // This copy's fingerprint, so other copies of the film can line the scene up
        val ref = withTimeoutOrNull(15_000L) { cleanStreamLocalTimeline() }
        val status = CleanStreamClient.contribute(
            serverUrl = config.serverUrl,
            contentId = contentKey,
            startMs = mark.first,
            endMs = mark.second,
            category = kind.category,
            severity = kind.severity,
            comment = kind.comment,
            ref = ref,
            channel = kind.channel,
            copy = cleanStreamCopy(),
        )
        showCleanStreamNotice(
            important = true,
            text = when (status) {
                null -> com.nuvio.tv.core.cleanstream.CleanText.t("Could not share the scene. Check the internet connection.", "تعذر إرسال المشهد. تحقق من الاتصال بالإنترنت.")
                "approved" -> com.nuvio.tv.core.cleanstream.CleanText.t("Shared ✓ It now applies for everyone. Thank you!", "تم الإرسال ✓ يطبق الآن للجميع. شكراً!")
                else -> com.nuvio.tv.core.cleanstream.CleanText.t("Shared ✓ It applies for you now, and for everyone once confirmed.", "تم الإرسال ✓ يطبق لك الآن، وللجميع بعد التأكيد.")
            },
        )
        // Reload so the new skip applies straight away for this viewer
        cleanSkipsKey = null
        fetchCleanStreamSkips(contentId, currentSeason, currentEpisode)
    }
}

/** The file being played (name and size, never its link), sent with marks and confirmations. */
internal fun PlayerRuntimeController.cleanStreamCopy(): com.nuvio.tv.core.cleanstream.CleanStreamCopy? =
    com.nuvio.tv.core.cleanstream.CleanStreamCopy.of(
        currentFilename ?: streamFilenameFromUrl(currentStreamUrl),
        currentStreamDescription,
        currentVideoSize,
    )

/** Title and file: the same copy plays again with the same timing. */
internal fun PlayerRuntimeController.cleanStreamCopyKey(contentKey: String): String =
    contentKey + "|" + (currentFilename ?: currentVideoSize?.toString() ?: currentStreamUrl.substringBefore('?').takeLast(80))

/**
 * Shift used before the alignment finishes: what this copy needed last time, else the
 * typical timing fix others shared for this title, plus this TV's own adjustment.
 */
internal fun PlayerRuntimeController.cleanStreamProvisionalShift(
    contentKey: String,
    corrections: List<com.nuvio.tv.core.cleanstream.TimingCorrection>,
): Long? {
    val learned = CleanStreamSettings.learnedShift(cleanStreamCopyKey(contentKey))
    val shared = corrections.map { it.offsetMs }.sorted().let { it.getOrNull(it.size / 2) }
    val base = learned ?: shared
    val manual = CleanStreamSettings.titleOffset(contentKey)
    return if (base == null && manual == null) null else (base ?: 0L) + (manual ?: 0L)
}

private fun CleanSkip.shiftedIfUnplaced(shift: Long?): CleanSkip =
    if (shift == null || refId != null) this
    else copy(startMs = (startMs + shift).coerceAtLeast(0L), endMs = (endMs + shift).coerceAtLeast(500L))

/**
 * True when a scrub-preview frame covering [startMs]..[endMs] (playback times) would
 * show part of a flagged scene, confirmed or not, so the filmstrip covers it up.
 */
internal fun PlayerRuntimeController.cleanStreamHidesPreview(startMs: Long, endMs: Long): Boolean =
    try {
        val config = CleanStreamSettings.current
        config.enabled && com.nuvio.tv.core.cleanstream.CleanStreamRules.hidesPreviewFrame(
            windowStartMs = startMs,
            windowEndMs = endMs,
            // AI scenes too, nudity included (its picture is blurred while it plays)
            scenes = cleanSkips + cleanPending + cleanAiSceneSkips(withNudity = true),
            offsetMs = config.offsetMs,
            marginMs = config.marginMs,
            isDisabled = { isCleanSkipDisabled(it) },
        )
    } catch (error: Exception) {
        com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled("cleanstream preview", error)
        false
    }

/** NuvioTv-Clean: one flagged scene or word mute on the progress bar, at this copy's times. */
internal data class CleanStreamBarMark(val startMs: Long, val endMs: Long, val mute: Boolean)

/**
 * NuvioTv-Clean: the flagged scenes and word mutes from the skip data, at the times they
 * play on this copy (timing adjustment included), for the marks on the progress bar.
 * Scenes the viewer turned off are left out; subtitle mutes are too (there are many).
 */
internal fun PlayerRuntimeController.cleanStreamBarMarks(): List<CleanStreamBarMark> =
    try {
        val config = CleanStreamSettings.current
        if (!config.enabled) emptyList()
        else (cleanSkips + cleanPending + cleanAiSceneSkips(withNudity = true))
            .filterNot { isCleanSkipDisabled(it) }
            .map { CleanStreamBarMark(it.startMs + config.offsetMs, it.endMs + config.offsetMs, mute = it.channel == "audio") }
            .distinctBy { Triple(it.startMs, it.endMs, it.mute) }
            .sortedBy { it.startMs }
    } catch (error: Exception) {
        emptyList()
    }

/** NuvioTv-Clean: ", 1.1 s each on average" for the sync report (one mute per word since December 2026). */
internal fun cleanMuteLengthNote(mutes: List<CleanSkip>): String =
    if (mutes.isEmpty()) "" else ", %.1f s each on average".format(java.util.Locale.US, mutes.map { it.endMs - it.startMs }.average() / 1000.0)
