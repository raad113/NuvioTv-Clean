@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import com.nuvio.tv.core.cleanstream.AiScene
import com.nuvio.tv.core.cleanstream.AiSceneFrame
import com.nuvio.tv.core.cleanstream.AiSceneKind
import com.nuvio.tv.core.cleanstream.CleanSkip
import com.nuvio.tv.core.cleanstream.CleanStreamConfig
import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices
import com.nuvio.tv.core.cleanstream.CleanStreamSceneModel
import com.nuvio.tv.core.cleanstream.CleanStreamSceneRules
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/*
 * NuvioTv-Clean: the AI scene filter (the owner's rules, December 2026).
 *
 * From the disk cache (normal way): the player's disk cache is on while the switch is on
 * (PlayerRuntimeControllerInitialization). CleanStreamCacheFrameReader reads one picture
 * every 2 s of film from what the player has ALREADY downloaded (never past the player's
 * buffered position, never from the network; no second connection), usually 30-60 s ahead
 * of the screen. The scene model (CleanStreamSceneModel) scores each picture (dark ones are
 * brightened first, as for NudeNet) and CleanStreamSceneRules turns the scores into scenes,
 * known before they are on screen:
 *  - nudity: the whole picture is blurred while it plays (CleanStreamAiBlurOverlay);
 *  - kissing and sex: given to the player as unconfirmed scenes, so a profile set to Skip
 *    skips them by itself and a profile set to Ask gets the scene card ("· AI").
 *
 * From the screen (fallback): when the cache can't be used (HLS/DASH, live TV, not enough
 * free space, cache reads failing), the picture on screen is copied once a second
 * (PixelCopy, ExoPlayer only) and scored. That can't look ahead, so the end of a scene isn't
 * known and nothing can be skipped: every flagged kind the profile doesn't allow is blurred
 * until the picture is clean again.
 *
 * Kinds the profile allows get nothing. No picture leaves the TV.
 */

private const val FRAME_HEIGHT = 224

/** Pictures are read only this far behind what the player has downloaded (safety for the reader's own small buffer). */
private const val BUFFER_EDGE_MS = 5_000L

/** Reading this slowly can't keep ahead of the film: use the screen instead. */
private const val TOO_SLOW_MS = 4_000L

/** Cache misses in a row (at moments the player should have downloaded) before using the screen instead. */
private const val MISSES_BEFORE_SCREEN = 15

/**
 * From the screen: the newest blurred part stays until two clean pictures in a row are seen
 * (at most this long past the newest picture, in case pictures stop coming). A short time
 * made the blur lift whenever a picture came late (Troy 6:00, build 226).
 */
private const val SCREEN_BLUR_TAIL_MS = 15_000L

/** Rounds of trying the cache reader, a minute apart (the screen is used in between). */
private const val READER_ROUNDS = 8
private const val READER_RETRY_MS = 60_000L
/** Marks a reader failure that trying again won't fix (no decoder can read the film). */
private const val NO_RETRY = "no-retry:"

/**
 * NuvioTv-Clean: the reader may use the TV's own video decoder (films the software decoder
 * can't read, e.g. 4K Dolby Vision). Switched off in builds 248-251 because sound and picture
 * drifted apart (Troy, builds 246-247); a TV restart fixed that, and it happened with the AI
 * off too, so the TV was the cause. On again (the owner's choice): the blur is on time.
 */
private const val READER_TV_DECODER_ENABLED = true

/** The cache reader's notes on this TV. */
private const val READER_PREFS = "cleanstream_ai_reader"

/** The TV's decoder was used by the reader while the film's player had an error: never again. */
private const val KEY_HARDWARE_DISTURBED = "hardware_disturbed"

/** Set while the reader uses the TV's decoder (when, on which version): left set by a crash. */
private const val KEY_HW_RUNNING = "hardware_running"
private const val KEY_HW_RUNNING_AT = "hardware_running_at"
private const val KEY_HW_RUNNING_VERSION = "hardware_running_version"

/** From the screen: one check a second while playing. */
private const val SCREEN_STEP_MS = 1_000L

/**
 * From the screen, within [SCREEN_FAST_FOR_MS] of a flagged picture: two checks a second, so
 * the blur comes back sooner after a cutaway (it was 1-2 s late, Troy 6:00, build 227), when
 * a check takes less than [SCREEN_FAST_MAX_CHECK_MS] on this TV.
 */
private const val SCREEN_FAST_STEP_MS = 500L
private const val SCREEN_FAST_FOR_MS = 30_000L
private const val SCREEN_FAST_MAX_CHECK_MS = 350L

/**
 * From the screen: the blur lifts only after clean pictures over at least this long. The screen
 * can't look ahead, so each lift in the middle of a scene showed it again for a few seconds
 * before the next picture brought the blur back (Troy 7:18 and 7:27, build 241, with a check
 * every 3 s): one or two clean-looking pictures inside a scene now keep the blur. 6 s until
 * build 249: the owner found the blur stayed too long after a scene; 3 s is about six checks.
 */
private const val SCREEN_MIN_CLEAN_MS = 3_000L

/** Called on each progress tick (only while Nuvio Clean is on). */
internal fun PlayerRuntimeController.checkCleanStreamAiScenes(positionMs: Long) {
    cleanAiScanPositionMs = positionMs
    cleanAiScanBufferedMs = _playbackTimeline.value.bufferedPosition
    cleanAiScanPlaying = _uiState.value.isPlaying
    val config = CleanStreamSettings.current
    if (!config.aiScenesEnabled) {
        if (cleanAiScanStream != null || cleanAiScenes.isNotEmpty()) stopCleanStreamAiScenes()
        // Scenes other TVs' AI found are blurred on every TV, even with the AI off here
        refreshCleanStreamAiBlur(positionMs)
        return
    }
    val stream = currentStreamUrl
    // Stopped for this film because it made the film stutter: what it found still applies
    if (cleanAiStutterStopped && cleanAiScanStream == stream) {
        refreshCleanStreamAiBlur(positionMs)
        return
    }
    if (cleanAiScanStream != stream) {
        stopCleanStreamAiScenes()
        cleanAiScanStream = stream
        startCleanStreamAiScan()
    }
    processCleanStreamTeach(positionMs)
    refreshCleanStreamAiBlur(positionMs)
    maybeSaveCleanStreamAiPictures()
}

/**
 * Wakes [refreshCleanStreamAiBlur] exactly at the next blur start or end within 3 s, so the blur
 * doesn't wait for the next progress tick (it came about a second late, Troy 6:00, build 236).
 */
private fun PlayerRuntimeController.timeCleanStreamAiBlur(positionMs: Long, spans: List<Pair<Long, Long>>) {
    val next = spans.flatMap { listOf(it.first, it.second) }.filter { it > positionMs }.minOrNull()
    if (next == null || next - positionMs > 3_000L || !_uiState.value.isPlaying) return
    if (cleanAiBlurTimerAt == next && cleanAiBlurTimer?.isActive == true) return
    cleanAiBlurTimer?.cancel()
    cleanAiBlurTimerAt = next
    val speed = _uiState.value.playbackSpeed.takeIf { it > 0f } ?: 1f
    cleanAiBlurTimer = launchCleanStream("cleanstream ai blur timer") {
        delay(((next - positionMs) / speed).toLong().coerceAtLeast(0L))
        val now = currentPlaybackPositionMs() ?: return@launchCleanStream
        refreshCleanStreamAiBlur(now.coerceAtLeast(next))
    }
}

/**
 * Blurs or unblurs the picture at [positionMs]. Runs on each progress tick, and from the
 * screen also as soon as a picture is scored (waiting for the next tick made the blur up to
 * half a second later).
 */
private fun PlayerRuntimeController.refreshCleanStreamAiBlur(positionMs: Long) {
    val config = CleanStreamSettings.current
    val shared = cleanSharedAiScenesNow()
    if (!config.aiScenesEnabled && shared.isEmpty() && !_uiState.value.cleanAiBlur) return
    val allowed = cleanAiAllowedKinds(config)
    // Scenes the viewer said were not nudity stay unblurred
    val notScenes = synchronized(cleanAiNotScenes) { cleanAiNotScenes.toList() }
    val scenes = (if (config.aiScenesEnabled) cleanAiScenes else emptyList())
        .filterNot { s -> notScenes.any { (a, b) -> s.startMs < b && a < s.endMs } }
    // Only scenes near the screen, so the pictures are looked at only when it matters
    val near = scenes.filter { positionMs >= it.startMs - 30_000L && positionMs < it.endMs + 30_000L }
    val validating = config.cleanValidating()
    // Adults' profiles: every AI kind not allowed is blurred (the owner's choice, build 233: "I liked it
    // to test what I see"); children's profiles: nudity blurred, kissing and sex skipped
    val blurKinds = if (config.cleanAiBlursAll()) AiSceneKind.entries.toSet() - allowed else setOf(AiSceneKind.NUDITY) - allowed
    // "Follow What to skip" with nudity on "Ask": only the scenes the viewer chose "Hide it" for
    val hides = synchronized(cleanAiHideScenes) { cleanAiHideScenes.toList() }
    val blurNear = if (config.cleanNudityAsks()) near.filter { s -> hides.any { (a, b) -> s.startMs < b && a < s.endMs } } else near
    var plannedFrom: Long? = null
    // Scenes other TVs' AI found are known ahead: blurred exactly from start to end (with the
    // safety margin), whatever this TV's own AI sees
    val sharedSpans = if (validating) emptyList() else {
        val kinds = blurKinds
        val list = if (config.cleanNudityAsks()) shared.filter { s ->
            s.kind != AiSceneKind.NUDITY || hides.any { (a, b) -> s.startMs < b && a < s.endMs }
        } else shared
        list.filter { it.kind in kinds }.map { (it.startMs - config.marginMs) to (it.endMs + config.marginMs) }
    }
    val sharedSpan = sharedSpans.firstOrNull { (a, b) -> positionMs >= a && positionMs < b }
    val ownBlur = if (near.isEmpty() || validating) {
        // Validation mode (editors, adults' profiles): the picture is never blurred
        false
    } else {
        val frames = synchronized(cleanAiSceneFrames) { cleanAiSceneFrames.toList() }
        if (cleanAiScreenMode) {
            // From the screen: every flagged kind not allowed, shot by shot; the newest part
            // stays until two clean pictures in a row are seen
            val kinds = AiSceneKind.entries.toSet() - allowed
            val spans = CleanStreamSceneRules.blurSpans(frames, near, kinds, openEnded = true, tailMs = SCREEN_BLUR_TAIL_MS, minCleanMs = SCREEN_MIN_CLEAN_MS)
            // Pictures remembered from an earlier viewing are known ahead: be on time for them
            if (cleanAiSavedPositions.isNotEmpty() || sharedSpans.isNotEmpty()) timeCleanStreamAiBlur(positionMs, spans + sharedSpans)
            spans.any { (a, b) -> positionMs >= a && positionMs < b }
        } else {
            // From the disk cache: shot by shot (lifted for cutaways), with the safety margin
            val spans = if (blurKinds.isEmpty() || blurNear.isEmpty()) emptyList() else
                // Open-ended like from the screen: when reading falls behind (slow TV, sparse key
                // frames), the newest flagged part stays blurred until clean pictures come
                // (it went off and on at Troy 7:29, build 238)
                CleanStreamSceneRules.blurSpans(
                    frames, blurNear, blurKinds, openEnded = true, tailMs = SCREEN_BLUR_TAIL_MS,
                    // Clean-looking close-ups inside a scene don't lift the blur (Troy 7:12, build 245)
                    joinMs = CleanStreamSceneRules.JOIN_AHEAD_MS,
                )
                    .map { (a, b) -> (a - config.marginMs) to (b + config.marginMs) }
            val span = spans.firstOrNull { (a, b) -> positionMs >= a && positionMs < b }
            plannedFrom = span?.first
            // Progress ticks come only every so often: be on time for the next start or end
            timeCleanStreamAiBlur(positionMs, spans + sharedSpans)
            span != null
        }
    }
    if (sharedSpans.isNotEmpty() && near.isEmpty()) timeCleanStreamAiBlur(positionMs, sharedSpans)
    if (!ownBlur && sharedSpan != null) plannedFrom = sharedSpan.first
    val blur = ownBlur || sharedSpan != null
    if (_uiState.value.cleanAiBlur != blur) {
        if (blur) {
            cleanAiBlurStartedAt = positionMs
            val s = (scenes + shared).firstOrNull { positionMs >= it.startMs - config.marginMs && positionMs < it.endMs + config.marginMs }
            cleanDiag("AI filter: blurred from ${formatDiagTime(positionMs)}" +
                (plannedFrom?.let { " (planned from ${formatDiagTime(it)})" } ?: "") +
                (s?.let { " (${it.kind.id} ${formatDiagTime(it.startMs)}-${formatDiagTime(it.endMs)}, " +
                    (if (it in shared) "from another TV)" else "score %.2f)".format(java.util.Locale.US, it.peak)) } ?: ""))
        }
        if (!blur) cleanDiag("AI filter: picture back at ${formatDiagTime(positionMs)}")
        // Adults get a card to say it was wrong; children's profiles don't
        val ask = blur && config.skipWithButton
        _uiState.update { it.copy(cleanAiBlur = blur, cleanAiBlurAsk = ask) }
    }
}

/**
 * The viewer answered on the blur card: [notNudity] = "✗ Not a scene" (the picture comes back
 * for this scene, and an editor's TV teaches the AI it was clean), false = ✕ (the card goes,
 * the blur stays).
 */
internal fun PlayerRuntimeController.answerCleanStreamBlurCard(notNudity: Boolean) {
    _uiState.update { it.copy(cleanAiBlurAsk = false) }
    if (!notNudity) return
    val position = currentPlaybackPositionMs() ?: return
    val margin = CleanStreamSettings.current.marginMs
    val hit = (cleanAiScenes + cleanSharedAiScenesNow())
        .filter { position >= it.startMs - margin - 2_000L && position < it.endMs + margin + 2_000L }
    val start = hit.minOfOrNull { it.startMs } ?: (cleanAiBlurStartedAt ?: position)
    val end = hit.maxOfOrNull { it.endMs } ?: (position + 2_000L)
    cleanAiNotScenes += start to end
    cleanDiag("AI filter: viewer said not nudity at ${formatDiagTime(position)} (${formatDiagTime(start)}-${formatDiagTime(end)})")
    teachCleanStream(com.nuvio.tv.core.cleanstream.CleanStreamSceneTeaching.SAFE, "not_a_scene", start, end)
    // A scene another TV's AI found, or this TV's own already sent as a hint: reported (an
    // editor's answer removes it for everyone)
    reportCleanStreamSharedAiWrong(start, end)
    reportCleanStreamOwnAiWrong(start, end)
    _uiState.update { it.copy(cleanAiBlur = false) }
}

/**
 * The film dropped many pictures while the AI filter ran: it stops for the rest of this film
 * (the owner's choice, December 2026). Scenes it already found stay blurred or skipped.
 */
internal fun PlayerRuntimeController.stopCleanStreamAiForStutter(dropped: Int, seconds: Long) {
    if (cleanAiStutterStopped) return
    cleanAiStutterStopped = true
    cleanAiScanJob?.cancel()
    cleanAiScanJob = null
    val was = cleanAiFilterWay
    cleanAiFilterWay = "stopped for this film: it dropped $dropped pictures in $seconds s (the film stuttered)" +
        (was?.let { "; before: $it" } ?: "")
    cleanDiag("AI filter: the film dropped $dropped pictures in $seconds s while the AI filter ran; the AI filter stops for this film so it plays smoothly")
    // A note on screen, so the viewer knows why the AI stopped (the owner's request)
    showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t(
        "The film was stuttering, so the AI scene check stopped for this film. Scenes it already found stay hidden.",
        "كان الفيلم يتقطّع، لذلك توقف فحص المشاهد بالذكاء الاصطناعي لهذا الفيلم. المشاهد التي وجدها تبقى مخفية.",
    ))
}

/** Stops the AI filter and forgets this film's AI scenes (setting off, new stream, Nuvio Clean off). */
internal fun PlayerRuntimeController.stopCleanStreamAiScenes() {
    // What the AI found is remembered for the next viewing of this copy
    if (cleanAiScanStream != null) saveCleanStreamAiPictures()
    cleanAiSavedKey = null
    cleanAiSavedPositions.clear()
    cleanAiScanJob?.cancel()
    cleanAiScanJob = null
    cleanAiScanStream = null
    cleanAiStutterStopped = false
    cleanAiScenes = emptyList()
    cleanAiSceneFrames.clear()
    resetCleanStreamTeach()
    cleanAiScreenMode = false
    cleanAiFilterWay = null
    cleanAiNotScenes.clear()
    cleanAiHideScenes.clear()
    cleanAiBlurStartedAt = null
    if (_uiState.value.cleanAiBlur) _uiState.update { it.copy(cleanAiBlur = false, cleanAiBlurAsk = false) }
}

/**
 * Validation mode is in effect: the editor switched it on, the TV has an editor key and the
 * profile is an adult's (`skipWithButton`). Children's profiles ignore it.
 */
/**
 * "Test the AI alone" (editors, adults' profiles, AI switch on): the skip data's scenes are left
 * out, as on a film nobody has marked, so only the AI hides scenes. Word mutes still apply.
 */
internal fun CleanStreamConfig.cleanAiAlone(): Boolean =
    aiAloneTest && aiScenesEnabled && editorKey.isNotBlank() && skipWithButton

internal fun CleanStreamConfig.cleanValidating(): Boolean =
    validationMode && editorKey.isNotBlank() && skipWithButton

/**
 * Adults' profiles (not in validation mode): AI scenes of every kind not allowed are blurred,
 * whether the kind is on Skip or Ask, never skipped or asked about with the scene card (the
 * owner's choice, build 233). Children's profiles skip AI kissing and sex and blur nudity.
 */
internal fun CleanStreamConfig.cleanAiBlursAll(): Boolean = skipWithButton && !cleanValidating() && aiBlurAll

/**
 * "Follow What to skip" (test setting off), adults' profiles with nudity on "Ask": AI nudity
 * gets the scene card ("Hide it") instead of the blur.
 */
internal fun CleanStreamConfig.cleanNudityAsks(): Boolean =
    skipWithButton && !aiBlurAll && !cleanValidating() && CleanStreamFilterChoices.Kind.NUDITY.name in askKinds

/** The kinds this profile allows ("Allow" in What to skip): no AI action for them. */
private fun cleanAiAllowedKinds(config: CleanStreamConfig): Set<AiSceneKind> {
    val modes = CleanStreamFilterChoices.fromSettings(
        config.levels.entries.associate { (cat, level) -> cat.key to level.key },
        config.askKinds,
    )
    return buildSet {
        if (modes[CleanStreamFilterChoices.Kind.KISSING] == CleanStreamFilterChoices.Mode.ALLOW) add(AiSceneKind.KISSING)
        if (modes[CleanStreamFilterChoices.Kind.SEX] == CleanStreamFilterChoices.Mode.ALLOW) add(AiSceneKind.SEX)
        if (modes[CleanStreamFilterChoices.Kind.NUDITY] == CleanStreamFilterChoices.Mode.ALLOW) add(AiSceneKind.NUDITY)
    }
}

/**
 * The AI's kissing and sex scenes as unconfirmed skips, for the skip logic, the scene card
 * and the progress bar (from the disk cache only: from the screen they are blurred instead).
 * Kinds the profile allows and scenes already in the skip data are left out. With
 * [withNudity], nudity scenes are included too (for hiding scrub pictures and the bar).
 */
internal fun PlayerRuntimeController.cleanAiSceneSkips(withNudity: Boolean = false, forActions: Boolean = false): List<CleanSkip> {
    val config = CleanStreamSettings.current
    // This TV's own AI scenes (from the disk cache only), and the ones other TVs' AI found,
    // which are known ahead on every TV (a shared scene this TV's AI found too is left out)
    val own = if (cleanAiScreenMode || !config.aiScenesEnabled) emptyList() else cleanAiScenes
    val shared = cleanSharedAiScenesNow().filterNot { s ->
        own.any { o -> o.kind == s.kind && o.startMs < s.endMs && s.startMs < o.endMs }
    }
    val scenes = own + shared
    if (scenes.isEmpty()) return emptyList()
    // Adults' profiles blur AI scenes instead: none to skip or ask about ([forActions])
    if (forActions && config.cleanAiBlursAll()) return emptyList()
    val known = (cleanSkips + cleanPending).filter { it.channel != "audio" }
        .map { (it.startMs + config.offsetMs) to (it.endMs + config.offsetMs) }
    val allowed = cleanAiAllowedKinds(config)
    val skips = CleanStreamSceneRules.asSkips(scenes, allowed, known, config.offsetMs)
    if (!withNudity || AiSceneKind.NUDITY in allowed) return skips
    return skips + scenes.filter { it.kind == AiSceneKind.NUDITY }.map {
        CleanSkip(
            startMs = it.startMs - config.offsetMs,
            endMs = it.endMs - config.offsetMs,
            channel = "video",
            label = "Nudity (AI)",
            category = "nudity",
            severity = "high",
            ai = true,
        )
    }
}

private fun PlayerRuntimeController.startCleanStreamAiScan() {
    cleanAiScanJob = launchCleanStream("cleanstream ai scenes") {
        val appContext = context.applicationContext
        val downloaded = withContext(Dispatchers.IO) {
            CleanStreamSceneModel.ensureDownloaded(appContext).also { ok ->
                // A newer head trained from editors' examples, when the server has one
                if (ok) CleanStreamSceneModel.refreshHead(appContext, CleanStreamSettings.current.serverUrl)
            }
        }
        if (!downloaded) {
            cleanAiFilterWay = "not running: the scene model could not be downloaded"
            cleanDiag("AI filter: the scene model could not be downloaded (${CleanStreamSceneModel.lastError})")
            return@launchCleanStream
        }
        // Pictures remembered from an earlier viewing of this copy (after the head is known)
        loadCleanStreamAiSaved()
        // Give the player a moment to start, so its cache is in use (or known not to be)
        delay(3_000L)
        val hasDuration = waitForCleanStreamDuration()
        val source = mediaSourceFactory.cacheOnlySource()
        val why = when {
            source == null -> mediaSourceFactory.cacheOnlyWhyNot()
            !hasDuration -> "no running time (live stream)"
            else -> null
        }
        if (why != null || source == null) {
            cleanDiag("AI filter: $why; using the screen instead")
            useCleanStreamScreen(why ?: "of an unknown reason")
            runCleanStreamAiScreenScan()
            return@launchCleanStream
        }
        // When the reader can't open the film, the screen is used meanwhile and the reader is
        // tried again every minute (build 229 tried once at the start, while the player was
        // still loading, and used the screen for the whole film)
        for (round in 1..READER_ROUNDS) {
            // Asked again each round (the player may have started the film again under another
            // address); every second round, also the cache file holding the most data, in case
            // the player stored the film under another name (build 236: all rounds failed)
            val fresh = mediaSourceFactory.cacheOnlySource() ?: source
            val fullest = if (round % 2 == 0) mediaSourceFactory.cacheOnlySourceFullest() else null
            if (fullest != null) cleanDiag("AI filter: trying the cache file with the most data")
            val reason = tryCleanStreamCacheReader(appContext, fullest ?: fresh, round) ?: return@launchCleanStream
            cleanDiag("AI filter: ${mediaSourceFactory.cacheOnlyState()}")
            useCleanStreamScreen(reason.removePrefix(NO_RETRY))
            if (round == READER_ROUNDS || reason.startsWith(NO_RETRY)) break
            withTimeoutOrNull(READER_RETRY_MS) { runCleanStreamAiScreenScan() }
        }
        runCleanStreamAiScreenScan()
    }
}

/** The filter switches its way of reading: its pictures go, those remembered from earlier stay. */
private fun PlayerRuntimeController.keepOnlyCleanStreamAiSavedFrames() {
    val left = synchronized(cleanAiSceneFrames) {
        cleanAiSceneFrames.removeAll { !isCleanStreamAiSavedFrame(it) }
        cleanAiSceneFrames.toList()
    }
    cleanAiScenes = if (left.isEmpty()) emptyList() else CleanStreamSceneRules.scenes(left)
}

/** From the screen from now on (until a later reader round works). */
private fun PlayerRuntimeController.useCleanStreamScreen(why: String) {
    if (!cleanAiScreenMode) keepOnlyCleanStreamAiSavedFrames()
    cleanAiScreenMode = true
    cleanAiFilterWay = "from the screen, because $why"
}

/**
 * One round of reading from the disk cache: opens the reader (3 tries; the TV's own decoder
 * when the software one can't decode the film) and reads until the film ends. Returns null
 * when it ended normally, else why the screen is used instead.
 */
private suspend fun PlayerRuntimeController.tryCleanStreamCacheReader(
    appContext: android.content.Context,
    source: PlayerMediaSourceFactory.CacheOnlySource,
    round: Int,
): String? {
    val reader = CleanStreamCacheFrameReader(appContext, source)
    try {
        // Opened where the film is playing now: the start of the film is not in the cache
        // after a resume (build 226: "PlaceholderDataSource cannot be opened").
        // When the software decoder can't decode the film (4K Dolby Vision, build 227),
        // the TV's own decoder is tried, unless it once disturbed the film on this TV
        val readerPrefs = appContext.getSharedPreferences(READER_PREFS, android.content.Context.MODE_PRIVATE)
        // Safety: the app closed with a crash while the TV's decoder was in use (build 231
        // closed with a native crash): never use it again on this TV
        if (readerPrefs.getBoolean(KEY_HW_RUNNING, false)) {
            val sameVersion = readerPrefs.getInt(KEY_HW_RUNNING_VERSION, -1) == com.nuvio.tv.BuildConfig.VERSION_CODE
            readerPrefs.edit().putBoolean(KEY_HW_RUNNING, false).commit()
            if (sameVersion && cleanAppCrashedSince(appContext, readerPrefs.getLong(KEY_HW_RUNNING_AT, 0L))) {
                readerPrefs.edit().putBoolean(KEY_HARDWARE_DISTURBED, true).commit()
                cleanDiag("AI filter: the app crashed while the reader used the TV's decoder; not used again on this TV")
                com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled(
                    "AI filter (TV decoder)",
                    IllegalStateException("The app crashed while the AI reader used the TV's video decoder; turned off on this TV"),
                )
            }
        }
        // ...and not again in a playback where sharing it made the film drop pictures
        val hardwareAllowed = READER_TV_DECODER_ENABLED &&
            !readerPrefs.getBoolean(KEY_HARDWARE_DISTURBED, false) && !cleanAiHardwareDrops
        var hardware = false
        var opened = false
        val errors = mutableListOf<String>()
        for (attempt in 1..3) {
            if (hardware) {
                // Kept set while the TV's decoder is in use; a crash leaves it set (see above)
                readerPrefs.edit().putBoolean(KEY_HW_RUNNING, true)
                    .putLong(KEY_HW_RUNNING_AT, System.currentTimeMillis())
                    .putInt(KEY_HW_RUNNING_VERSION, com.nuvio.tv.BuildConfig.VERSION_CODE).commit()
            }
            if (reader.open(startPositionMs = cleanAiScanPositionMs, hardware = hardware)) { opened = true; break }
            errors += (if (hardware) "TV decoder: " else "") + reader.lastError.orEmpty()
            reader.closePlayer()
            if (attempt == 3) break
            val decoderFailed = reader.lastError.orEmpty().contains("decod", ignoreCase = true)
            if (decoderFailed && !hardware && hardwareAllowed) {
                cleanDiag("AI filter: the software decoder can't read this film (${reader.lastError}); trying the TV's video decoder")
                hardware = true
            } else {
                delay(5_000L)
            }
        }
        // Safety: the film's player had an error while the TV's decoder was tried: never again here
        if (hardware && !_uiState.value.error.isNullOrBlank()) {
            readerPrefs.edit().putBoolean(KEY_HARDWARE_DISTURBED, true).apply()
        }
        if (!opened) {
            val tried = errors.distinct().joinToString(" / ")
            cleanDiag("AI filter: the cache reader couldn't open the film, try $round of $READER_ROUNDS ($tried); using the screen" +
                if (round < READER_ROUNDS) ", trying again in a minute" else "")
            // No decoder on this TV can read the film: trying again won't help
            val decodersFailed = errors.isNotEmpty() && errors.all { it.contains("decod", ignoreCase = true) } &&
                (hardware || !hardwareAllowed)
            if (decodersFailed && !READER_TV_DECODER_ENABLED) {
                cleanDiag("AI filter: the TV's own decoder is not used for reading ahead (it made sound and picture drift apart); using the screen")
            }
            return (if (decodersFailed) NO_RETRY else "") + "the cache reader couldn't open the film ($round tries): $tried"
        }
        val how = if (reader.usesHardware) " with the TV's video decoder" else ""
        if (cleanAiScreenMode) {
            // Switching from the screen: the screen's pictures are dropped, reading starts here
            keepOnlyCleanStreamAiSavedFrames()
            cleanAiScreenMode = false
        }
        cleanAiFilterWay = "from the disk cache$how"
        cleanDiag("AI filter: from the disk cache$how (up to what the player has downloaded; decoder ${reader.decoderName ?: "?"})")
        var noted = false
        // Watched by the playback-health check: dropped pictures stop the reader (see Health)
        cleanAiReaderOnHardware = reader.usesHardware
        val reason = try {
            runCleanStreamAiCacheScan(reader) {
                // The first picture read: say how (decoder, 8 or 10 bit), for the sync report
                if (!noted) {
                    noted = true
                    cleanDiag("AI filter: first picture read ahead (decoder ${reader.decoderName ?: "?"}, ${reader.pictureFormat})")
                }
            }
        } finally {
            cleanAiReaderOnHardware = false
        } ?: return null
        cleanDiag("AI filter: the disk cache stopped working ($reason); using the screen instead")
        // The film suffered from sharing the TV's decoder: no more tries in this playback
        if (cleanAiHardwareDrops && reader.usesHardware) return NO_RETRY + "the disk cache stopped working: $reason"
        return "the disk cache stopped working: $reason"
    } catch (error: Throwable) {
        // Any reader trouble (also a LinkageError from the player library) means: use the screen
        if (error is kotlinx.coroutines.CancellationException) throw error
        cleanDiag("AI filter: cache reader error (${error.javaClass.simpleName}: ${error.message?.take(120)}); using the screen instead")
        com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled("AI filter (cache reader)", RuntimeException(error))
        return "cache reader error: ${error.javaClass.simpleName}"
    } finally {
        withContext(NonCancellable) {
            reader.release()
            appContext.getSharedPreferences(READER_PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_HW_RUNNING, false).apply()
        }
    }
}

/**
 * Whether Android recorded a crash or freeze of this app since [since] (Android 11+; swiping
 * the app away or a low-memory closing is not a crash). Older Android can't tell: then yes.
 */
private fun cleanAppCrashedSince(context: android.content.Context, since: Long): Boolean {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return true
    return runCatching {
        val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        am.getHistoricalProcessExitReasons(context.packageName, 0, 5).any { exit ->
            exit.timestamp >= since && exit.reason in setOf(
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE,
                android.app.ApplicationExitInfo.REASON_CRASH,
                android.app.ApplicationExitInfo.REASON_ANR,
            )
        }
    }.getOrDefault(true)
}

/**
 * Scores one picture (dark ones brightened first, as build 212 does for NudeNet). A picture
 * flagged as nudity or sex is looked at by NudeNet too (the body check, December 2026: bare
 * chests, swimwear and dark bedroom shots were blurred): without a bare body part its nudity
 * or sex score is lowered under the line (`CleanStreamSceneRules.bodyCheck`). When NudeNet
 * can't run, the scores stay as they are. The early blur from the middle part waits for it.
 */
private fun PlayerRuntimeController.scoreCleanStreamAiPicture(
    bitmap: Bitmap,
    onMiddle: ((Map<AiSceneKind, Float>) -> Unit)? = null,
): CleanStreamSceneModel.Result? {
    val bright = brightenCleanStreamFrame(bitmap)
    if (bright !== bitmap) cleanAiSceneBrightened++
    val appContext = context.applicationContext
    // NudeNet looks at the whole picture once, whether the middle part or the whole asked first
    var boxes: List<com.nuvio.tv.core.cleanstream.AiBox>? = null
    var looked = false
    fun checked(scores: Map<AiSceneKind, Float>): Map<AiSceneKind, Float> {
        if (!CleanStreamSceneRules.needsBodyCheck(scores)) return scores
        if (!looked) {
            looked = true
            boxes = runCatching { com.nuvio.tv.core.cleanstream.CleanStreamNudeNet.detectTiled(appContext, bright) }.getOrNull()
            if (boxes != null) cleanAiBodyChecks++
        }
        return boxes?.let { CleanStreamSceneRules.bodyCheck(scores, it) } ?: scores
    }
    return try {
        val result = CleanStreamSceneModel.scoreDetailed(
            appContext,
            bright,
            onMiddle?.let { early -> { middle: Map<AiSceneKind, Float> -> early(checked(middle)) } },
        ) ?: return null
        val scores = checked(result.scores)
        if (scores == result.scores) {
            result
        } else {
            cleanAiBodyCleared++
            CleanStreamSceneModel.Result(scores, result.embeddings)
        }
    } finally {
        if (bright !== bitmap) bright.recycle()
    }
}

/** Adds a scored picture and works out the scenes again. */
private fun PlayerRuntimeController.addCleanStreamAiPicture(positionMs: Long, result: CleanStreamSceneModel.Result) {
    val scores = result.scores
    // Editors' TVs keep the picture's numbers for a while, to teach the AI (never the picture)
    noteCleanStreamTeachFrame(positionMs, result)
    val frames = synchronized(cleanAiSceneFrames) {
        // A picture first added from its middle part alone (see the screen check) gets its full scores
        cleanAiSceneFrames.removeAll { it.positionMs == positionMs }
        cleanAiSceneFrames += AiSceneFrame(positionMs, scores)
        cleanAiSceneFrames.toList()
    }
    val before = cleanAiScenes.size
    val scenes = CleanStreamSceneRules.scenes(frames)
    cleanAiScenes = scenes
    if (scenes.size != before) {
        scenes.maxByOrNull { it.startMs }?.let { s ->
            cleanDiag("AI filter: ${s.kind.id} ${formatDiagTime(s.startMs)}-${formatDiagTime(s.endMs)} (score %.2f, %d found)"
                .format(java.util.Locale.US, s.peak, scenes.size))
        }
    }
}

/**
 * Reads ahead from the disk cache until the film ends or the job stops. Returns null when it
 * ended normally, or why the cache can't be used any more (then the screen takes over).
 */
private suspend fun PlayerRuntimeController.runCleanStreamAiCacheScan(
    reader: CleanStreamCacheFrameReader,
    onPicture: () -> Unit = {},
): String? {
    var cursor = cleanAiScanPositionMs
    var lastKeyFrameMs = -1L
    val exact = ArrayDeque<Long>()
    var failuresInRow = 0
    var missesInRow = 0
    var reads = 0
    var readMsTotal = 0L
    while (kotlinx.coroutines.currentCoroutineContext().isActive) {
        // Safety: with the TV's decoder, an error in the film's own player stops the reader for
        // good on this TV (the film comes first)
        if (reader.usesHardware && !_uiState.value.error.isNullOrBlank()) {
            context.applicationContext.getSharedPreferences(READER_PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_HARDWARE_DISTURBED, true).apply()
            return "the film's player had an error while the reader used the TV's decoder (not used again on this TV)"
        }
        // The film dropped too many pictures while sharing the TV's decoder (see Health)
        if (reader.usesHardware && cleanAiHardwareDrops) {
            return "the film dropped pictures while the reader used the TV's decoder"
        }
        val position = cleanAiScanPositionMs
        val resumed = CleanStreamSceneRules.resumeFrom(cursor, position)
        if (resumed != cursor) {
            // A seek: start again from where playback is now
            cursor = resumed
            lastKeyFrameMs = -1L
            exact.clear()
        }
        val duration = currentPlaybackDurationMs()
        if (duration > 0 && cursor >= duration - 1_000L && exact.isEmpty()) {
            delay(2_000L)
            continue
        }
        val request = exact.firstOrNull() ?: cursor
        // Only what the player has already downloaded; never ask for more (no network)
        val downloadedTo = cleanAiScanBufferedMs - BUFFER_EDGE_MS
        if (request > downloadedTo || CleanStreamSceneRules.aheadEnough(request, position)) {
            delay(1_000L)
            continue
        }
        val exactAt = exact.removeFirstOrNull()
        val started = SystemClock.elapsedRealtime()
        when (val result = reader.frameAt(request, exact = exactAt != null, height = FRAME_HEIGHT)) {
            is CleanStreamCacheFrameReader.Result.NotCached -> {
                // Not in the cache (yet): wait, never fetch
                missesInRow++
                if (missesInRow >= MISSES_BEFORE_SCREEN) return "$missesInRow reads in a row were not in the cache"
                delay(2_000L)
            }
            is CleanStreamCacheFrameReader.Result.Same -> {
                // The previous picture again: this moment stays unknown (not clean), move on
                cleanAiSamePictures++
                if (exactAt == null) cursor += CleanStreamSceneRules.STEP_MS
            }
            is CleanStreamCacheFrameReader.Result.Failed -> {
                failuresInRow++
                if (failuresInRow == 1) cleanDiag("AI filter: a picture couldn't be read (${result.reason})")
                if (failuresInRow >= 5) return result.reason
                if (exactAt == null) cursor += CleanStreamSceneRules.STEP_MS
            }
            is CleanStreamCacheFrameReader.Result.Frame -> {
                missesInRow = 0
                val scores = withContext(cleanAiSceneDispatcher) { scoreCleanStreamAiPicture(result.bitmap) }
                result.bitmap.recycle()
                val readMs = SystemClock.elapsedRealtime() - started
                reads++
                readMsTotal += readMs
                val avgReadMs = readMsTotal / reads
                cleanAiAvgReadMs = avgReadMs
                if (scores == null) {
                    failuresInRow++
                    if (CleanStreamSceneModel.loadFailed || failuresInRow >= 5) {
                        cleanAiFilterWay = "stopped: the scene model can't run on this device"
                        cleanDiag("AI filter: the scene model can't run on this device; stopped (${CleanStreamSceneModel.lastError})")
                        return null
                    }
                } else {
                    failuresInRow = 0
                    onPicture()
                    addCleanStreamAiPicture(result.positionMs, scores)
                }
                if (reads == 5 && avgReadMs > TOO_SLOW_MS) return "too slow on this TV ($avgReadMs ms a picture)"
                if (exactAt == null) {
                    val t = result.positionMs
                    // Key frames far apart: read the pictures in between too, if reading keeps up
                    if (lastKeyFrameMs >= 0) exact.addAll(CleanStreamSceneRules.gapFill(lastKeyFrameMs, t, avgReadMs))
                    lastKeyFrameMs = maxOf(lastKeyFrameMs, t)
                    cursor = maxOf(t, request) + CleanStreamSceneRules.STEP_MS
                }
            }
        }
    }
    return null
}

/** Fallback: the picture on screen, once a second while playing (ExoPlayer only). */
private suspend fun PlayerRuntimeController.runCleanStreamAiScreenScan() {
    var copyFails = 0
    var warned = false
    var checkMs = Long.MAX_VALUE
    var screenChecks = 0
    var lastStarted = 0L
    var screenMsTotal = 0L
    var lastFlaggedAt = Long.MIN_VALUE / 2
    while (kotlinx.coroutines.currentCoroutineContext().isActive) {
        // Faster near a scene, if this TV checks quickly enough
        val fast = checkMs < SCREEN_FAST_MAX_CHECK_MS && cleanAiScanPositionMs - lastFlaggedAt < SCREEN_FAST_FOR_MS
        // The wait counts from the last check's start: a slow check (about 1.6 s on a TV also
        // running the editors' NudeNet check) had made pictures come only every 2 s or more
        val step = if (fast) SCREEN_FAST_STEP_MS else SCREEN_STEP_MS
        delay((step - (SystemClock.elapsedRealtime() - lastStarted)).coerceIn(100L, step))
        if (!cleanAiScanPlaying) continue
        val started = SystemClock.elapsedRealtime()
        lastStarted = started
        val position = currentPlaybackPositionMs() ?: cleanAiScanPositionMs
        val bitmap = grabCleanStreamFrame(FRAME_HEIGHT)
        if (bitmap == null) {
            copyFails++
            if (copyFails >= 5 && !warned) {
                warned = true
                cleanAiFilterWay = "from the screen, but the picture can't be copied (${if (isUsingMpvEngine()) "mpv player" else "no picture"})"
                cleanDiag("AI filter: the picture on screen can't be copied with this player; nothing is checked")
            }
            continue
        }
        copyFails = 0
        // The blur overlay reuses this picture instead of copying the screen itself (see below)
        runCatching {
            val w = 32
            val h = (w.toFloat() * bitmap.height / bitmap.width).toInt().coerceIn(1, 32)
            cleanAiScreenSmall = Bitmap.createScaledBitmap(bitmap, w, h, true)
            cleanAiScreenSmallAt = SystemClock.elapsedRealtime()
        }
        val scores = withContext(cleanAiSceneDispatcher) {
            scoreCleanStreamAiPicture(bitmap) { middle ->
                // The middle part is flagged: blur now, the sides can only add to it (each part takes
                // about 0.6 s, so this is about a second sooner on a wide film, Troy build 254)
                val flagged = CleanStreamSceneRules.THRESHOLDS.any { (k, t) -> (middle[k] ?: 0f) >= t }
                if (flagged) launchCleanStream("cleanstream ai early blur") {
                    val frames = synchronized(cleanAiSceneFrames) {
                        if (cleanAiSceneFrames.none { it.positionMs == position }) cleanAiSceneFrames += AiSceneFrame(position, middle)
                        cleanAiSceneFrames.toList()
                    }
                    cleanAiScenes = CleanStreamSceneRules.scenes(frames)
                    lastFlaggedAt = position
                    refreshCleanStreamAiBlur(currentPlaybackPositionMs() ?: position)
                }
            }
        }
        bitmap.recycle()
        if (scores == null) {
            if (CleanStreamSceneModel.loadFailed) {
                cleanAiFilterWay = "stopped: the scene model can't run on this device"
                cleanDiag("AI filter: the scene model can't run on this device; stopped (${CleanStreamSceneModel.lastError})")
                return
            }
            continue
        }
        checkMs = SystemClock.elapsedRealtime() - started
        screenChecks++
        screenMsTotal += checkMs
        cleanAiAvgReadMs = screenMsTotal / screenChecks
        addCleanStreamAiPicture(position, scores)
        if (CleanStreamSceneRules.THRESHOLDS.any { (k, t) -> (scores.scores[k] ?: 0f) >= t }) lastFlaggedAt = position
        // Blur (or unblur) straight away, at where the film is now
        refreshCleanStreamAiBlur(currentPlaybackPositionMs() ?: (position + checkMs))
    }
}


/** Waits up to 30 s for the player to know the running time; false for live streams. */
private suspend fun PlayerRuntimeController.waitForCleanStreamDuration(): Boolean {
    repeat(30) {
        if (currentPlaybackDurationMs() > 0L) return true
        delay(1_000L)
    }
    return false
}

/* ------------------------------------------------------------------ */
/* The blur: a tiny live copy of the picture, stretched and blurred    */
/* ------------------------------------------------------------------ */

/**
 * The picture on screen copied very small (32 px wide), for the blur overlay. Stretched to
 * the whole screen it shows only soft colours: movement stays visible, nothing else. Null
 * when it can't be copied (then the overlay stays a plain dark cover).
 */
internal suspend fun PlayerRuntimeController.grabCleanStreamBlurFrame(): Bitmap? = withContext(Dispatchers.Main) {
    // From the screen, the AI already copies the picture (up to twice a second): reuse it.
    // Copying a 4K Dolby Vision picture several more times a second made the picture fall
    // behind the sound for moments while the blur was on (Troy, build 248, MediaTek TV).
    if (cleanAiScreenMode) {
        val recent = cleanAiScreenSmall?.takeIf { SystemClock.elapsedRealtime() - cleanAiScreenSmallAt < 3_000L }
        return@withContext recent?.let { runCatching { it.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() }
    }
    val root: View = (if (isUsingMpvEngine()) mpvView else exoPlayerView) ?: return@withContext null
    val surface = findCleanBlurSurface(root) ?: return@withContext null
    val w = surface.width.takeIf { it > 0 } ?: return@withContext null
    val h = surface.height.takeIf { it > 0 } ?: return@withContext null
    val outW = 32
    val outH = (outW.toFloat() * h / w).toInt().coerceIn(1, 32)
    when (surface) {
        is TextureView -> runCatching { surface.getBitmap(outW, outH) }.getOrNull()
        is SurfaceView -> {
            if (!surface.holder.surface.isValid) return@withContext null
            val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val ok = withTimeoutOrNull(500L) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        PixelCopy.request(surface, bitmap, { result ->
                            if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
                        }, Handler(Looper.getMainLooper()))
                    }.onFailure { if (cont.isActive) cont.resume(false) }
                }
            } == true
            if (ok) bitmap else { bitmap.recycle(); null }
        }
        else -> null
    }
}

private fun findCleanBlurSurface(view: View): View? = when (view) {
    is SurfaceView, is TextureView -> view
    is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findCleanBlurSurface(view.getChildAt(it)) }
    else -> null
}


/** For the sync report: which way the AI filter used for this film, and what it found. */
internal fun PlayerRuntimeController.cleanAiScenesSummary(): String {
    if (cleanAiScanStream == null) return "AI filter: off"
    val scenes: List<AiScene> = cleanAiScenes
    val byKind = scenes.groupingBy { it.kind.id }.eachCount()
    return "AI filter: ${cleanAiFilterWay ?: "starting"}; ${cleanAiSceneFrames.size} pictures checked" +
        (if (cleanAiAvgReadMs > 0) " ($cleanAiAvgReadMs ms each)" else "") +
        (if (cleanAiSamePictures > 0) ", $cleanAiSamePictures repeated picture(s) skipped" else "") +
        (if (cleanAiSavedPositions.isNotEmpty()) ", ${cleanAiSavedPositions.size} remembered from an earlier viewing" else "") +
        ", brightened $cleanAiSceneBrightened" +
        (if (cleanAiBodyChecks > 0) ", body check $cleanAiBodyChecks (cleared $cleanAiBodyCleared nudity/sex picture(s))" else "") +
        "; ${byKind["kissing"] ?: 0} kissing, ${byKind["nudity"] ?: 0} nudity, ${byKind["sex"] ?: 0} sex" +
        "; AI head ${CleanStreamSceneModel.headVersion.let { if (it > 0) "trained version $it" else "first (from written descriptions, v${CleanStreamSceneModel.firstHeadName})" }}" + cleanStreamTeachSummary()
}
