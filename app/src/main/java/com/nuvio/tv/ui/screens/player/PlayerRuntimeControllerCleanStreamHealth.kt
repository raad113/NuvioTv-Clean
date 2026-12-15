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
    } else if (buffering && !cleanStallCounted && now - cleanBufferingSince >= STALL_MS &&
        player.bufferedPosition - player.currentPosition < 1_000
    ) {
        cleanStallCounted = true
        checkCleanStreamStalledCopy(player.currentPosition)
    } else if (!buffering && cleanBufferingSince != 0L) {
        val waited = now - cleanBufferingSince
        cleanBufferingTotalMs += waited
        cleanBufferingSince = 0L
        cleanStallCounted = false
        cleanDiag("Loading pause #$cleanBufferingCount ended after ${waited / 100 / 10.0} s")
    }
    watchCleanStreamDroppedPictures(player, now)
}

/** Pictures the film's video decoder had to drop so far (late pictures), or -1. */
internal fun PlayerRuntimeController.cleanDroppedPictures(): Int =
    runCatching { _exoPlayer?.videoDecoderCounters?.let { it.ensureUpdated(); it.droppedBufferCount } }.getOrNull() ?: -1

/**
 * NuvioTv-Clean: while the AI reader shares the TV's video decoder, the film must not suffer.
 * Many dropped pictures in a short time mean the decoder can't keep up with both, and picture
 * and sound drift apart (Troy, build 246, 4K Dolby Vision on a MediaTek TV): the reader then
 * stops using the TV's decoder for this playback ([cleanAiHardwareDrops]). If the film still
 * drops as many while the AI filter runs any other way (from the screen), the AI filter stops
 * for the rest of this film ([cleanAiStutterStopped]; the owner's choice after I Play Rocky,
 * build 277: 4K, 6 s a picture from the screen, 146 dropped pictures in 3 minutes, a tiny
 * freeze every 2 s).
 */
private fun PlayerRuntimeController.watchCleanStreamDroppedPictures(player: androidx.media3.exoplayer.ExoPlayer, now: Long) {
    val hardwareWatch = cleanAiReaderOnHardware && !cleanAiHardwareDrops
    val aiWatch = cleanAiScanJob?.isActive == true && !cleanAiStutterStopped
    // The editors' AI hint checks (a screen copy every 3 s) made films stutter too (I Play Rocky,
    // build 282, with the AI scene filter off: 20 dropped pictures in 12 s)
    val hintsWatch = cleanAiHintsActive && !cleanAiHintsStutterStopped
    if (!hardwareWatch && !aiWatch && !hintsWatch) {
        cleanDropWindowAt = 0L
        return
    }
    if (player.playbackState != Player.STATE_READY || !player.isPlaying) return
    val dropped = cleanDroppedPictures().takeIf { it >= 0 } ?: return
    if (cleanDropWindowAt == 0L || now - cleanDropWindowAt > DROP_WINDOW_MS || dropped < cleanDropWindowStart) {
        cleanDropWindowAt = now
        cleanDropWindowStart = dropped
        return
    }
    val inWindow = dropped - cleanDropWindowStart
    if (inWindow >= DROPS_TOO_MANY) {
        val seconds = (now - cleanDropWindowAt) / 1000
        // A fresh count for the next step
        cleanDropWindowAt = 0L
        if (hardwareWatch) {
            cleanAiHardwareDrops = true
            cleanDiag("AI filter: the film dropped $inWindow pictures in $seconds s while the reader used the TV's decoder (picture and sound can drift apart); the reader stops using it")
        } else if (aiWatch) {
            stopCleanStreamAiForStutter(inWindow, seconds)
        } else {
            cleanAiHintsStutterStopped = true
            cleanAiHintsActive = false
            cleanDiag("AI hints: the film dropped $inWindow pictures in $seconds s while the picture was checked; the checks stop for this film so it plays smoothly")
            showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t(
                "The film was stuttering, so the AI picture check (editors) stopped for this film.",
                "كان الفيلم يتقطّع، لذلك توقف فحص الصورة بالذكاء الاصطناعي (للمحررين) لهذا الفيلم.",
            ))
        }
    }
}

/** Dropped pictures within [DROP_WINDOW_MS] that stop the AI reader from using the TV's decoder. */
private const val DROPS_TOO_MANY = 20
private const val DROP_WINDOW_MS = 30_000L

/** One line for the report header: the video's size and the pauses so far. */
internal fun PlayerRuntimeController.cleanStreamHealthLine(): String {
    val player = _exoPlayer ?: return "Playback: other player engine (no details)"
    val f = player.videoFormat
    val video = f?.let { "${it.width}x${it.height} ${it.sampleMimeType ?: ""} ${if (it.bitrate > 0) "${it.bitrate / 1_000_000.0} Mbit/s" else "bitrate unknown"}" } ?: "unknown"
    val ahead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0) / 1000
    val dropped = cleanDroppedPictures()
    return "Playback: video $video, ready ahead ${ahead} s, loading pauses $cleanBufferingCount (${cleanBufferingTotalMs / 1000} s in total)" +
        (if (dropped >= 0) ", dropped pictures $dropped" else "") + cleanStreamSoundPart(player)
}

/** The sound: its format, the audio delay in use (and its parts) and where it plays, for the report. */
private fun PlayerRuntimeController.cleanStreamSoundPart(player: androidx.media3.exoplayer.ExoPlayer): String = runCatching {
    val a = player.audioFormat
    val format = a?.let { "${it.sampleMimeType ?: it.codecs ?: "?"} ${it.channelCount} ch" } ?: "unknown"
    val parts = audioDelayParts
    val route = currentAudioOutputRoute?.let { (if (it.isBluetooth) "Bluetooth " else if (it.isUsb) "USB " else "") + it.label.take(40) } ?: "unknown"
    "; sound $format, audio delay ${_uiState.value.audioDelayMs} ms (device ${parts.deviceMs}, stream ${parts.streamMs}, " +
        "this film ${parts.sessionAdjustMs}), out $route"
}.getOrDefault("")

private const val STALL_MS = 20_000L

/**
 * A pause of 20 s with nothing loaded ahead, at the same spot (within 5 s) as an earlier
 * one, means this copy is broken there: it is remembered so "Best for this TV" never
 * recommends it again, and the sources list opens once so another copy can be chosen.
 */
private fun PlayerRuntimeController.checkCleanStreamStalledCopy(position: Long) {
    val again = cleanStallPositions.any { kotlin.math.abs(it - position) <= 5_000 }
    cleanStallPositions += position
    val at = "${position / 60_000}:${"%02d".format(position / 1000 % 60)}"
    cleanDiag("Loading stuck at $at with nothing loaded ahead" + if (again) " (again at the same spot)" else "")
    if (!again) return
    val copy = cleanStreamCopy()
    val videoId = currentVideoId ?: contentId ?: return
    com.nuvio.tv.core.cleanstream.CleanStreamStalledCopies.remember(context, videoId, copy?.name, copy?.size)
    cleanDiag("This copy stops at $at: it won't be recommended on this TV again")
    if (cleanStallOffered) return
    cleanStallOffered = true
    android.widget.Toast.makeText(
        context,
        com.nuvio.tv.core.cleanstream.CleanText.t(
            "This copy keeps stopping at $at. Choose another source.",
            "هذه النسخة تتوقف عند $at. اختر مصدرًا آخر."
        ),
        android.widget.Toast.LENGTH_LONG
    ).show()
    showSourcesPanel()
}
