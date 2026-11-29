package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.media3.common.Player

/*
 * NuvioTv-Clean: a record of how smoothly the video plays, for the sync report.
 *
 * Each time playback stops to load (the spinning circle) a line is written with
 * how long it waited and how much video was ready, so a report shows whether
 * the stream is too large for the connection or something else stops it.
 */

/** Called on each progress tick (main thread). */
internal fun PlayerRuntimeController.trackCleanStreamPlaybackHealth() {
    val player = _exoPlayer ?: return
    val buffering = player.playbackState == Player.STATE_BUFFERING
    val now = SystemClock.elapsedRealtime()
    if (buffering && cleanBufferingSince == 0L) {
        cleanBufferingSince = now
        cleanBufferingCount++
        cleanDiag("Loading pause #$cleanBufferingCount started, video ready ahead: ${(player.bufferedPosition - player.currentPosition).coerceAtLeast(0) / 100 / 10.0} s")
    } else if (!buffering && cleanBufferingSince != 0L) {
        val waited = now - cleanBufferingSince
        cleanBufferingTotalMs += waited
        cleanBufferingSince = 0L
        cleanDiag("Loading pause #$cleanBufferingCount ended after ${waited / 100 / 10.0} s")
    }
}

/** One line for the report header: the video's size and the pauses so far. */
internal fun PlayerRuntimeController.cleanStreamHealthLine(): String {
    val player = _exoPlayer ?: return "Playback: other player engine (no details)"
    val f = player.videoFormat
    val video = f?.let { "${it.width}x${it.height} ${it.sampleMimeType ?: ""} ${if (it.bitrate > 0) "${it.bitrate / 1_000_000.0} Mbit/s" else "bitrate unknown"}" } ?: "unknown"
    val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0) / 1000
    return "Playback: video $video, ready ahead ${ahead} s, loading pauses $cleanBufferingCount (${cleanBufferingTotalMs / 1000} s in total)"
}
