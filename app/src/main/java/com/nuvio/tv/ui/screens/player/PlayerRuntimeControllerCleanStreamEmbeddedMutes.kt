package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.C
import com.nuvio.tv.core.cleanstream.CleanSkip
import com.nuvio.tv.core.cleanstream.SubtitleProfanity
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleCueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * NuvioTv-Clean: strong language from the subtitles inside the video file.
 *
 * Mutes used to come only from add-on subtitle files (the one shown, and an English
 * one for the spoken words). With a built-in subtitle on screen and no English
 * subtitle online (a new episode: OpenSubtitles had none for Nocturne S1E7), nothing
 * was muted at all (December 2026). The player already reads the text of every
 * built-in text track as it loads the film ahead of the screen (AutoSync's
 * EmbeddedSubtitleCueStore), so those lines are checked here too: English tracks
 * for the words actually spoken, Arabic ones for Arabic words. Their times are the
 * video's own, so no lining up is needed, and nothing more is downloaded.
 */

/** How often the lines read so far are checked for new swear words. */
private const val EMBEDDED_MUTE_CHECK_MS = 3_000L

/** Called on every progress tick; the work itself runs at most every few seconds, off the main thread. */
internal fun PlayerRuntimeController.refreshCleanStreamEmbeddedMutes(config: com.nuvio.tv.core.cleanstream.CleanStreamConfig) {
    val stream = currentStreamUrl
    if (!config.enabled || !config.subtitleMuteEnabled || stream.isBlank()) {
        if (cleanEmbeddedMutes.isNotEmpty()) cleanEmbeddedMutes = emptyList()
        return
    }
    // A new stream starts from nothing
    if (cleanEmbeddedMutesStream != stream) {
        cleanEmbeddedMutesStream = stream
        cleanEmbeddedMutes = emptyList()
        cleanEmbeddedSeen.clear()
        cleanEmbeddedTracks = ""
        cleanEmbeddedWords = config.customMuteWords
    }
    // The viewer's own words changed: check every line again
    if (cleanEmbeddedWords != config.customMuteWords) {
        cleanEmbeddedWords = config.customMuteWords
        cleanEmbeddedSeen.clear()
    }
    val now = SystemClock.elapsedRealtime()
    if (cleanEmbeddedBusy || now - cleanEmbeddedCheckedAt < EMBEDDED_MUTE_CHECK_MS) return
    cleanEmbeddedCheckedAt = now
    cleanEmbeddedBusy = true
    val words = config.customMuteWords
    launchCleanStream("embedded mutes") {
        try {
            val result = withContext(Dispatchers.Default) { findEmbeddedMutes(stream, words) }
            if (currentStreamUrl != stream || result == null) return@launchCleanStream
            val (found, tracks) = result
            if (found.isNotEmpty()) {
                // Lines read again after a seek are the same words: keep one mute per stretch
                cleanEmbeddedMutes = mergeMutes(cleanEmbeddedMutes + found)
            }
            // Written when the languages or the number of mutes change, not for every new line
            // (a line a few seconds filled the sync report, build 243)
            val note = "${tracks.replace(Regex(" \\d+ lines"), "")}|${cleanEmbeddedMutes.size}"
            if (note != cleanEmbeddedTracks) {
                cleanEmbeddedTracks = note
                cleanDiag("Mutes: the video's own subtitles $tracks; ${cleanEmbeddedMutes.size} mute(s) so far${cleanMuteLengthNote(cleanEmbeddedMutes)}")
            }
        } finally {
            cleanEmbeddedBusy = false
        }
    }
}

/**
 * New swear words in the English and Arabic built-in tracks read so far, and a short
 * description of those tracks for the sync report. Null when nothing can be read.
 */
private fun PlayerRuntimeController.findEmbeddedMutes(stream: String, words: String): Pair<List<CleanSkip>, String>? {
    val tracks = EmbeddedSubtitleCueStore.candidateTracks(stream, "en")
        .filter { (it.selectionFlags and C.SELECTION_FLAG_FORCED) == 0 }
        .filter { languageOf(it.language) != null }
        // Only tracks whose text could be read (picture subtitles have none)
        .filter { track -> track.cues.count { it.text.isNotBlank() } >= 3 }
    if (tracks.isEmpty()) return null
    val fresh = mutableListOf<SubtitleProfanity.Cue>()
    tracks.forEach { track ->
        track.cues.forEach { cue ->
            if (cue.text.isBlank()) return@forEach
            val key = "${cue.startTimeMs}:${cue.text.hashCode()}"
            if (cleanEmbeddedSeen.add(key)) fresh += SubtitleProfanity.Cue(cue.startTimeMs, cue.endTimeMs, cue.text)
        }
    }
    // The newest lines kept in mind, so a long film doesn't keep every line ever seen
    if (cleanEmbeddedSeen.size > 20_000) cleanEmbeddedSeen.clear()
    val found = if (fresh.isEmpty()) emptyList() else SubtitleProfanity.findMutes(fresh, words)
    val described = tracks
        .groupBy { languageOf(it.language) }
        .map { (lang, list) -> "$lang ${list.sumOf { t -> t.cues.size }} lines" }
        .sorted()
        .joinToString(", ")
    return found to "($described)"
}

/** "English" or "Arabic" for the languages whose swear words are known, else null. */
private fun languageOf(language: String?): String? {
    val lang = language?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
    return when (lang) {
        "en", "eng", "english" -> "English"
        "ar", "ara", "arabic" -> "Arabic"
        else -> null
    }
}

/** Overlapping or touching mutes become one. */
private fun mergeMutes(mutes: List<CleanSkip>): List<CleanSkip> {
    val sorted = mutes.sortedBy { it.startMs }
    val merged = mutableListOf<CleanSkip>()
    for (m in sorted) {
        val last = merged.lastOrNull()
        if (last != null && m.startMs <= last.endMs) {
            if (m.endMs > last.endMs) merged[merged.size - 1] = last.copy(endMs = m.endMs)
        } else {
            merged += m
        }
    }
    return merged
}
