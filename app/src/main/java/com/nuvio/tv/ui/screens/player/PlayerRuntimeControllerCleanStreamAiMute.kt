package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanSkip
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.SubtitleProfanity
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncFallback

/*
 * NuvioTv-Clean: AI muting from the audio.
 *
 * Nuvio RS's speech sync recognises the English words actually spoken, with
 * their times in the film, and listens a little ahead of the playhead. Every
 * recognised swear word becomes a short mute, independent of any subtitle, so
 * it works even when no subtitle matches the film's timing. It only uses words
 * the speech sync has already recognised, so it adds no work for the TV.
 */

/** Look at newly recognised words this often. */
private const val AI_MUTE_POLL_MS = 1_000L
/** Mute from a little before the word starts to after it ends (words are short). */
private const val AI_MUTE_BEFORE_MS = 150L
private const val AI_MUTE_AFTER_MS = 650L

/** Called on each progress tick (cheap: works at most once a second). */
internal fun PlayerRuntimeController.refreshCleanStreamAiMutes() {
    val config = CleanStreamSettings.current
    if (!config.enabled || !config.subtitleMuteEnabled) return
    val now = android.os.SystemClock.elapsedRealtime()
    if (now - cleanAiMutePolledAt < AI_MUTE_POLL_MS) return
    cleanAiMutePolledAt = now
    val stream = currentStreamUrl
    if (stream != cleanAiMuteStream) {
        cleanAiMuteStream = stream
        cleanAiMutes = emptyList()
        cleanAiMuteSeen.clear()
    }
    val words = runCatching { AudioSyncFallback.heardWords(this) }.getOrNull().orEmpty()
    if (words.isEmpty()) return
    val fresh = words.filter { cleanAiMuteSeen.add("${(it.timeSec * 10).toLong()}|${it.text}") }
    if (fresh.isEmpty()) return
    val cues = fresh.map { w ->
        val ms = (w.timeSec * 1000).toLong()
        SubtitleProfanity.Cue((ms - AI_MUTE_BEFORE_MS).coerceAtLeast(0L), ms + AI_MUTE_AFTER_MS, w.text)
    }
    val found = SubtitleProfanity.findMutes(cues, config.customMuteWords)
    if (found.isEmpty()) return
    cleanAiMutes = (cleanAiMutes + found.map { it.copy(label = "Strong language (heard)") }).sortedBy { it.startMs }
    cleanDiag("AI mute: ${found.size} swear word(s) heard, first at ${formatDiagTime(found.first().startMs)} (${cleanAiMutes.size} in total)")
}

/** An AI mute covering [positionMs], if any. */
internal fun PlayerRuntimeController.cleanAiMuteAt(positionMs: Long): CleanSkip? =
    cleanAiMutes.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs }
