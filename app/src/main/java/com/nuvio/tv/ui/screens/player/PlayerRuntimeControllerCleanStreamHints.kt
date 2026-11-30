package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanStreamSoundNotes
import com.nuvio.tv.core.cleanstream.SubtitleProfanity
import com.nuvio.tv.core.cleanstream.TimingRef
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync
import kotlinx.coroutines.withContext

/*
 * NuvioTv-Clean: editor hints from hearing-impaired subtitles.
 *
 * Once per copy of a film (and TV), a minute into playback, the English
 * subtitles on offer are checked for sound notes such as [kissing] or
 * [moaning]. The richest one, if it is a hearing-impaired subtitle, gives
 * possible kissing and sex scenes (CleanStreamSoundNotes). They are placed on
 * this copy and sent to the server, where an editor confirms or dismisses
 * them on the admin page. Nothing is skipped here because of them.
 */

/** Wait this long into playback, so the video and the alignment come first. */
private const val HINTS_AFTER_MS = 90_000L

/** English subtitles downloaded at most to find a hearing-impaired one. */
private const val HINTS_MAX_SUBTITLES = 6

/** Called on each progress tick. */
internal fun PlayerRuntimeController.maybeFindCleanStreamHints(positionMs: Long) {
    if (cleanHintsStarted || positionMs < HINTS_AFTER_MS) return
    val contentKey = cleanContentKey ?: return
    if (!contentKey.startsWith("tt")) return
    // This copy's timing is needed to place the hints (and to send its fingerprint)
    val local = cleanLocalRef ?: return
    val copyKey = cleanStreamCopyKey(contentKey)
    cleanHintsStarted = true
    if (CleanStreamSettings.hintsDone(copyKey)) return
    launchCleanStream("cleanstream hints") {
        // English subtitles from the add-ons (hearing-impaired ones are often named so) and from OpenSubtitles
        val fromAddons = (_uiState.value.addonSubtitles + cleanAllAddonSubtitles).distinctBy { it.url }
            .filter { pickEnglishSubtitle(listOf(it)) != null }
            .sortedByDescending { s -> Regex("\\b(sdh|hi|cc|hearing)\\b", RegexOption.IGNORE_CASE).containsMatchIn(s.id) }
        val candidates = (fromAddons + CleanStreamClient.fetchEnglishSubtitles(contentKey, HINTS_MAX_SUBTITLES))
            .distinctBy { it.url }
            .take(HINTS_MAX_SUBTITLES)
        var best: List<SubtitleProfanity.Cue> = emptyList()
        var bestNotes = 0
        for (subtitle in candidates) {
            val cues = SubtitleProfanity.loadCues(subtitle.url, subtitle.headers)
            val notes = CleanStreamSoundNotes.notes(cues).size
            if (notes > bestNotes) { best = cues; bestNotes = notes }
        }
        if (bestNotes < CleanStreamSoundNotes.MIN_NOTES_FOR_SDH) {
            cleanDiag("Hints: no hearing-impaired English subtitle among ${candidates.size} (most sound notes: $bestNotes)")
            CleanStreamSettings.setHintsDone(copyKey)
            return@launchCleanStream
        }
        val found = CleanStreamSoundNotes.hints(best)
        if (found.isEmpty()) {
            cleanDiag("Hints: hearing-impaired subtitle with $bestNotes sound notes, no possible scenes")
            CleanStreamSettings.setHintsDone(copyKey)
            return@launchCleanStream
        }
        // Place them on this copy, as the swear words are
        val subtitleRef = best.map { it.startMs to it.endMs }.sortedBy { it.first }.distinct()
            .takeIf { it.size >= TimingRef.MIN_CUES }
            ?.let { TimingRef("subtitle", null, it) }
            ?: return@launchCleanStream
        val placed = withContext(AutomaticSubtitleSync.autoSyncDispatcher) {
            found.mapNotNull { h ->
                val t = CleanStreamAligner.transformAt(local, subtitleRef, h.startMs) ?: return@mapNotNull null
                val start = t.map(h.startMs)
                h.copy(startMs = start, endMs = t.map(h.endMs).coerceAtLeast(start + 1_000))
            }
        }
        cleanDiag("Hints: ${found.size} possible scenes in a hearing-impaired subtitle ($bestNotes sound notes), ${placed.size} placed on this copy: " +
            placed.take(6).joinToString { "${formatDiagTime(it.startMs)} ${it.kind}" })
        if (placed.isEmpty()) return@launchCleanStream
        val sent = CleanStreamClient.sendHints(CleanStreamSettings.current.serverUrl, contentKey, placed, local)
        cleanDiag("Hints: ${if (sent) "sent for an editor to check" else "could not be sent"}")
        if (sent) CleanStreamSettings.setHintsDone(copyKey)
    }
}
