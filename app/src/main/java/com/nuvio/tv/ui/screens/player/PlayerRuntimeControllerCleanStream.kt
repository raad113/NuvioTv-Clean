package com.nuvio.tv.ui.screens.player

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
        cleanSkips = emptyList()
        cleanPending = emptyList()
        cleanSkipsRaw = emptyList()
        cleanPendingRaw = emptyList()
        cleanSkipsKey = null
        cleanContentKey = null
        recomputeMergedSkipIntervals()
        return
    }
    val requestKey = "$contentKey|${config.serverUrl}|${config.levels.values.joinToString { it.key }}"
    if (requestKey == cleanSkipsKey) return
    cleanSkipsKey = requestKey
    cleanContentKey = contentKey
    cleanSkips = emptyList()
    cleanPending = emptyList()
    cleanSkipsRaw = emptyList()
    cleanPendingRaw = emptyList()
    cleanAlignKey = null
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
    releaseCleanStreamMute()
    cleanHintsStarted = false

    launchCleanStream("cleanstream") {
        val result = withTimeoutOrNull(20_000L) { CleanStreamClient.fetchSkips(contentKey, config) }
            ?: com.nuvio.tv.core.cleanstream.CleanStreamSkips()
        // The viewer may have moved to another title while this was loading
        if (cleanSkipsKey == requestKey) {
            val skips = result.skips
            // Used as they are until they are lined up with this copy (maybeAlignCleanStreamSkips)
            cleanSkipsRaw = skips
            cleanPendingRaw = result.pending
            // Until the alignment has finished (it needs this copy's subtitles, which take a
            // little while), scenes without a fingerprint are moved by the shift learned the
            // last time this copy played, or else by the timing fix others shared
            val early = cleanStreamProvisionalShift(contentKey, result.corrections)
            cleanSkips = skips.map { it.shiftedIfUnplaced(early) }
            cleanPending = result.pending.map { it.shiftedIfUnplaced(early) }
            if (early != null) cleanDiag("Before alignment: scenes without a fingerprint moved ${early / 100 / 10.0} s (learned or shared)")
            cleanCorrections = result.corrections
            cleanAnchors = result.anchors
            cleanMatchedCorrectionMs = null
            cleanAlignKey = null
            recomputeMergedSkipIntervals()
            // Once per title (not after a reload, e.g. when a shared scene was just saved),
            // with a hint on how to mark a scene that was missed (hold OK on any remote)
            if (cleanStartNoticeKey != contentKey) {
                cleanStartNoticeKey = contentKey
                val total = skips.size + result.pending.size
                val buttons = CleanStreamSettings.current.skipWithButton
                showCleanStreamNotice(durationMs = CLEAN_START_NOTICE_MS, important = true, text = when {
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
                })
            }
        }
    }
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
    refreshCleanStreamSubtitleMutes(config)
    maybeAlignCleanStreamSkips()
    if (!config.enabled) {
        releaseCleanStreamMute()
        return
    }
    refreshCleanStreamAiMutes()
    maybeFindCleanStreamHints(positionMs)
    if (config.skipWithButton) trackCleanStreamAsk(positionMs, config.offsetMs)
    // Timing adjustment and safety margin from settings
    val startShift = config.offsetMs - config.marginMs
    val endShift = config.offsetMs + config.marginMs
    // Profiles that skip by themselves (e.g. children's) also skip unconfirmed scenes,
    // so they stay protected while the data is being checked
    // so they stay protected while the data is being checked. Unconfirmed word mutes apply
    // on every profile (muting a word costs nothing if it was marked wrongly)
    val candidates = if (config.skipWithButton) cleanSkips + cleanPending.filter { it.channel == "audio" } else cleanSkips + cleanPending
    val active: CleanSkip? = candidates.firstOrNull {
        positionMs >= it.startMs + startShift && positionMs < it.endMs + endShift - CLEAN_END_MARGIN_MS &&
            !isCleanSkipDisabled(it)
    }

    // Strong language found in the subtitles (already at on-screen times, delay included)
    val subtitleMute: CleanSkip? = if (config.subtitleMuteEnabled) {
        cleanSubtitleMutes.firstOrNull {
            positionMs >= it.startMs - SUBTITLE_MUTE_PAD_MS &&
                positionMs < it.endMs + SUBTITLE_MUTE_PAD_MS
        } ?: cleanAiMuteAt(positionMs) // or a swear word the speech sync heard in the audio
    } else null

    val muteTarget: CleanSkip? = when {
        active?.channel == "audio" -> active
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
    // This profile prefers a "Skip" button (see cleanStreamPendingIntervals)
    if (config.skipWithButton) return

    val now = SystemClock.elapsedRealtime()
    if (now - cleanLastSeekAt < CLEAN_SEEK_GUARD_MS) return
    cleanLastSeekAt = now

    val duration = currentPlaybackDurationMs().takeIf { it > 0 } ?: Long.MAX_VALUE
    val target = (active.endMs + endShift + 50).coerceIn(0L, duration)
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
    if (shown == null && english == null) return
    val sync = shown?.let { cleanSubtitleSync(it.url) }
    // The subtitle delay is part of the key: mutes are stored at the times they happen on screen
    // ...and this copy's timing once known (read by the skip alignment), so the English
    // words are placed again as soon as it is there
    val localKey = cleanLocalRef?.let { "${it.kind}${it.cues.size}" }
    val key = "${shown?.url}|${english?.url}|${config.customMuteWords}|${sync?.first}|$currentStreamUrl|${state.subtitleDelayMs}|$localKey"
    val shownDelayMs = state.subtitleDelayMs.toLong()
    if (key == cleanSubtitleSourceKey) return
    cleanSubtitleSourceKey = key
    cleanSubtitleMutes = emptyList()

    launchCleanStream("subtitle mutes") {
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
        cleanDiag("Mutes: ${mutes.size} from the shown subtitle${shown?.let { " (${it.lang}, synced: ${sync != null}, delay $shownDelayMs ms)" } ?: " (none shown)"}")
        cleanSubtitleMutes = mutes.sortedBy { it.startMs }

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
                    val placed = withContext(com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.autoSyncDispatcher) {
                        // Lines close together share one match, to save work
                        var last: Pair<Long, CleanStreamAligner.Transform?>? = null
                        found.mapNotNull { m ->
                            val transform = last?.takeIf { abs(it.first - m.startMs) <= 60_000L }?.second
                                ?: CleanStreamAligner.transformAt(local, englishRef, m.startMs).also { last = m.startMs to it }
                                ?: return@mapNotNull null
                            val start = transform.map(m.startMs)
                            m.copy(startMs = start, endMs = transform.map(m.endMs).coerceAtLeast(start + 200))
                        }
                    }
                    // Keep the watched subtitle's own mutes; add English ones that are not already covered
                    val extra = placed.filter { e -> mutes.none { it.startMs - 1_000 <= e.endMs && e.startMs <= it.endMs + 1_000 } }
                    cleanDiag("Mutes: ${placed.size} of ${found.size} English words lined up (first at ${placed.take(3).joinToString { formatDiagTime(it.startMs) }}), ${extra.size} added")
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
        CleanStreamClient.vote(serverUrl, contentKey, segmentId, up = true, ref = ref, placed = placed)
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
    if (position - start < 1_000L) {
        showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t("Too short, nothing saved.", "قصير جداً، لم يُحفظ شيء."))
        return
    }

    // Store times as they are in the reference copy (remove the local timing adjustment)
    val startMs = (start - config.offsetMs).coerceAtLeast(0L)
    val endMs = (position - config.offsetMs).coerceAtLeast(startMs + 1_000L)
    // Ask what kind of scene it was; "Kissing" is sent if nothing is chosen in time
    cleanPendingMark = startMs to endMs
    _uiState.update { it.copy(cleanShareEndsAt = SystemClock.elapsedRealtime() + CLEAN_SHARE_DELAY_MS) }
    cleanShareJob = launchCleanStream("cleanstream") {
        delay(CLEAN_SHARE_DELAY_MS)
        cleanShareJob = null
        chooseCleanStreamMark(CleanStreamMarkKind.KISSING)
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
