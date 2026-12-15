package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * NuvioTv-Clean: "Send sync report" (timing panel).
 *
 * Nuvio Clean notes what it did with the film's timing: which subtitles and
 * sync it used, how each skip was placed and how many words it muted. The
 * viewer can send these notes to the skip server when timing looks wrong.
 * They contain times and counts only: no subtitle text, no addresses.
 */

private const val CLEAN_DIAG_MAX_LINES = 150

/** Note one step, with the playback position at the time. */
internal fun PlayerRuntimeController.cleanDiag(text: String) {
    // From the UI state: the player itself may only be asked on the main thread
    val pos = _playbackTimeline.value.currentPosition.takeIf { it > 0 }
    val line = "[${pos?.let { formatDiagTime(it) } ?: "-"}] $text"
    synchronized(cleanDiagLines) {
        cleanDiagLines.addLast(line)
        while (cleanDiagLines.size > CLEAN_DIAG_MAX_LINES) cleanDiagLines.removeFirst()
    }
}

internal fun formatDiagTime(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d:%02d.%01d".format(s / 3600, (s / 60) % 60, s % 60, (ms % 1000) / 100)
}

/** Send the notes, with the current state, to the skip server. */
internal fun PlayerRuntimeController.sendCleanStreamSyncReport() {
    val state = _uiState.value
    val config = CleanStreamSettings.current
    val header = buildString {
        appendLine("Sync report")
        appendLine("Title: ${cleanStreamReadableTitle()} · $cleanContentKey")
        appendLine("Position: ${currentPlaybackPositionMs()?.let { formatDiagTime(it) }}  Length: ${formatDiagTime(currentPlaybackDurationMs())}")
        val selected = state.selectedAddonSubtitle
        appendLine("Selected add-on subtitle: ${selected?.let { "${it.lang} (${it.id.take(24)})" } ?: "none (built-in or off)"}")
        // Which built-in subtitle is chosen and whether any of its lines reached the screen
        // (December 2026: a built-in Arabic subtitle stayed blank until it was chosen again)
        val builtIn = state.subtitleTracks
        val chosen = builtIn.firstOrNull { it.index == state.selectedSubtitleTrackIndex }
        val cues = subtitleCueTracker.state.value
        appendLine("Built-in subtitles: ${builtIn.size}; chosen: ${chosen?.let { "#${it.index} ${it.language ?: "?"} ${it.codec ?: ""}${if (it.isForced) " forced" else ""}${if (it.isSelected) " (player: on)" else " (player: off)"}" } ?: "none"}; subtitle changes on screen: ${cues.version}, showing now: ${if (cues.visible) "yes" else "no"}")
        appendLine("Subtitle delay: ${state.subtitleDelayMs} ms  Sync: ${selected?.url?.let { cleanSubtitleSync(it)?.first } ?: "none"}")
        appendLine("Add-on subtitles: ${state.addonSubtitles.joinToString { it.lang }.take(300)}")
        appendLine(cleanStreamHealthLine())
        appendLine("Local fingerprint: ${cleanLocalRef?.let { "${it.kind}, ${it.cues.size} lines" } ?: "none"}")
        appendLine("Skips: ${cleanSkipsRaw.size} confirmed, ${cleanPendingRaw.size} unconfirmed, anchors ${cleanAnchors.size}, corrections ${cleanCorrections.size}")
        appendLine("Mutes ready: ${cleanSubtitleMutes.size}  From the video's own subtitles: ${cleanEmbeddedMutes.size}  AI mutes (heard): ${cleanAiMutes.size}  Words heard: ${runCatching { com.nuvio.tv.ui.screens.player.audiosync.AudioSyncFallback.heardWords(this@sendCleanStreamSyncReport).size }.getOrDefault(0)}  Mute setting: ${config.subtitleMuteEnabled}${if (_uiState.value.cleanMuteOff) " (switched off with the mute button)" else ""}  Skip button: ${config.skipWithButton}")
        appendLine("AI hints: setting ${if (config.aiHintsEnabled) (if (config.aiScenesEnabled) "on (paused while Find scenes with AI runs)" else "on") else "off"}, editor key ${if (config.editorKey.isBlank()) "none" else "yes"}, player ${if (isUsingMpvEngine()) "mpv" else "normal"}, checks $cleanAiChecks, picture copy failed $cleanAiGrabFails, frames kept ${cleanAiFrames.size}${if (cleanAiDisabled) ", turned off (model couldn't run)" else ""}${com.nuvio.tv.core.cleanstream.CleanStreamNudeNet.lastError?.let { ", last error: $it" } ?: ""}")
        appendLine("Validation mode: ${if (config.cleanValidating()) "on" else if (config.validationMode) "on, but not on this profile (children's profile or no editor key)" else "off"}; AI scenes here: ${when { config.cleanValidating() -> "cards only" ; config.cleanAiBlursAll() -> "blurred (test mode)" ; config.skipWithButton -> "follow What to skip" + (if (config.cleanNudityAsks()) ", nudity card" else "") ; else -> "kissing/sex skipped, nudity blurred" }}; test the AI alone: ${if (config.cleanAiAlone()) "on (marked scenes left out)" else if (config.aiAloneTest) "on, but not here (needs the AI switch, an editor key and an adults' profile)" else "off"}")
        appendLine("Genuine app: ${com.nuvio.tv.core.cleanstream.CleanStreamDeviceProof.status}")
        appendLine(cleanSharedAiSummary())
        appendLine("${cleanAiScenesSummary()} (setting ${if (config.aiScenesEnabled) "on" else "off"})${com.nuvio.tv.core.cleanstream.CleanStreamSceneModel.lastError?.let { ", last error: $it" } ?: ""}")
        cleanAiScenes.take(15).forEach { s -> appendLine("  AI ${s.kind.id} ${formatDiagTime(s.startMs)} - ${formatDiagTime(s.endMs)} score %.2f".format(java.util.Locale.US, s.peak)) }
        // Every picture's scores over the last 4 minutes (and a minute ahead), so a scene's timing and
        // a wrong kind can be checked picture by picture: k = kissing, n = nudity, s = sex (0-100)
        run {
            val now = currentPlaybackPositionMs() ?: 0L
            val pics = synchronized(cleanAiSceneFrames) { cleanAiSceneFrames.toList() }
                .filter { it.positionMs in (now - 240_000L)..(now + 60_000L) }
                .sortedBy { it.positionMs }
            if (pics.isNotEmpty()) {
                appendLine("AI pictures (time  kissing nudity sex, 0-100; * = over its line):")
                pics.takeLast(180).forEach { f ->
                    fun v(k: com.nuvio.tv.core.cleanstream.AiSceneKind, tag: String): String {
                        val x = f.scores[k] ?: 0f
                        val over = x >= (com.nuvio.tv.core.cleanstream.CleanStreamSceneRules.THRESHOLDS[k] ?: 1f)
                        return "$tag${(x * 100).toInt()}${if (over) "*" else ""}"
                    }
                    appendLine("  ${formatDiagTime(f.positionMs)}  ${v(com.nuvio.tv.core.cleanstream.AiSceneKind.KISSING, "k")} ${v(com.nuvio.tv.core.cleanstream.AiSceneKind.NUDITY, "n")} ${v(com.nuvio.tv.core.cleanstream.AiSceneKind.SEX, "s")}")
                }
            }
        }
        appendLine("This TV's timing adjustment: ${cleanContentKey?.let { CleanStreamSettings.titleOffset(it) } ?: "none"}  Global offset: ${config.offsetMs}")
        appendLine("Placed skips (start, end):")
        (cleanSkips + cleanPending).sortedBy { it.startMs }.take(40).forEach { s ->
            appendLine("  ${formatDiagTime(s.startMs)} - ${formatDiagTime(s.endMs)} ${s.label}${if (s.refId != null) " [fingerprint]" else ""}")
        }
        appendLine("First mutes:")
        cleanSubtitleMutes.take(15).forEach { m -> appendLine("  ${formatDiagTime(m.startMs)} - ${formatDiagTime(m.endMs)}") }
        if (cleanEmbeddedMutes.isNotEmpty()) appendLine("First mutes from the video's own subtitles:")
        cleanEmbeddedMutes.take(15).forEach { m -> appendLine("  ${formatDiagTime(m.startMs)} - ${formatDiagTime(m.endMs)}") }
        appendLine("Steps:")
    }
    val steps = synchronized(cleanDiagLines) { cleanDiagLines.joinToString("\n") }
    // NuvioTv-Clean: AutoSync's own short log (where it got to, why it stopped)
    val autoSyncLines = runCatching { com.nuvio.tv.ui.screens.player.autosync.AutoSyncDebugLog.briefReport() }.getOrDefault(emptyList())
    val autoSync = if (autoSyncLines.isEmpty()) "" else "\nAutoSync details (last runs):\n" + autoSyncLines.joinToString("\n")
    launchCleanStream("cleanstream report") {
        val sent = withContext(Dispatchers.IO) { CleanStreamClient.sendReportNow("sync", header + steps + autoSync) }
        showCleanStreamNotice(
            important = true,
            text = if (sent) com.nuvio.tv.core.cleanstream.CleanText.t("Sync report sent. Thank you!", "تم إرسال تقرير التوقيت. شكراً!")
            else com.nuvio.tv.core.cleanstream.CleanText.t("Could not send the report. Try again in a few minutes.", "تعذر إرسال التقرير. حاول مرة أخرى بعد دقائق."),
        )
    }
}

/**
 * NuvioTv-Clean: the film or episode by name for the sync report, such as
 * "The Night Of (2016) · S1E2 · The Beach" or "Titanic (1997)".
 */
internal fun PlayerRuntimeController.cleanStreamReadableTitle(): String {
    val state = _uiState.value
    val season = state.currentSeason
    val episode = state.currentEpisode
    return if (season != null && episode != null) {
        val show = state.contentName?.takeIf { it.isNotBlank() } ?: state.title
        val year = state.releaseYear?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        val name = state.currentEpisodeTitle?.takeIf { it.isNotBlank() && it != show }?.let { " · $it" }.orEmpty()
        "$show$year · S${season}E$episode$name"
    } else {
        val year = state.releaseYear?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        "${state.title.ifBlank { "Unknown title" }}$year"
    }
}
