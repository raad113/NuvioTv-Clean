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
import androidx.media3.common.MediaItem
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.ExperimentalFrameExtractor
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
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
import java.util.concurrent.ExecutionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/*
 * NuvioTv-Clean: AI scenes found ahead of playback (the owner's request, December 2026).
 *
 * A second, quiet reader opens the same stream and decodes one picture every 2 s of film
 * (key frames, so each costs one picture), up to a minute ahead of the screen. The scene
 * model (CleanStreamSceneModel) scores each picture and CleanStreamSceneRules turns the
 * scores into scenes, so they are known before they are on screen:
 *  - nudity: the whole picture is blurred while it plays (CleanStreamAiBlurOverlay), on
 *    every profile that doesn't allow nudity;
 *  - kissing and sex: given to the player as unconfirmed scenes, so a profile set to Skip
 *    (children) skips them by itself and a profile set to Ask (adults) gets the scene
 *    card ("· AI"). "✓ Right" on the card sends the scene as this viewer's mark.
 * Only software decoders are used, so the TV's video decoder is left to the film. Streams
 * that need request headers can't be read ahead (the reader can't send them).
 * No picture leaves the TV.
 */

private const val FRAME_HEIGHT = 224
private const val READ_TIMEOUT_MS = 20_000L

/** Reading this slowly can't keep ahead of the film: stop for this film. */
private const val TOO_SLOW_MS = 4_000L

/** Called on each progress tick (only while Nuvio Clean is on). */
internal fun PlayerRuntimeController.checkCleanStreamAiScenes(positionMs: Long) {
    cleanAiScanPositionMs = positionMs
    val config = CleanStreamSettings.current
    if (!config.aiScenesEnabled) {
        stopCleanStreamAiScenes()
        return
    }
    val stream = currentStreamUrl
    if (cleanAiScanStream != stream) {
        stopCleanStreamAiScenes()
        cleanAiScanStream = stream
        startCleanStreamAiScan(stream, currentHeaders)
    }
    // Blur while a nudity scene plays (unless this profile allows nudity)
    val blur = AiSceneKind.NUDITY !in cleanAiAllowedKinds(config) &&
        CleanStreamSceneRules.blurAt(positionMs, cleanAiScenes, config.marginMs)
    if (_uiState.value.cleanAiBlur != blur) {
        _uiState.update { it.copy(cleanAiBlur = blur) }
        if (blur) cleanDiag("AI scenes: blurred from ${formatDiagTime(positionMs)} (nudity)")
    }
}

/** Stops reading ahead and forgets this film's AI scenes (setting off, new stream, Nuvio Clean off). */
internal fun PlayerRuntimeController.stopCleanStreamAiScenes() {
    cleanAiScanJob?.cancel()
    cleanAiScanJob = null
    cleanAiScanStream = null
    cleanAiScenes = emptyList()
    cleanAiSceneFrames.clear()
    if (_uiState.value.cleanAiBlur) _uiState.update { it.copy(cleanAiBlur = false) }
}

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
 * and the progress bar. Kinds the profile allows and scenes already in the skip data are
 * left out. With [withNudity], nudity scenes are included too (for hiding scrub pictures).
 */
internal fun PlayerRuntimeController.cleanAiSceneSkips(withNudity: Boolean = false): List<CleanSkip> {
    val scenes = cleanAiScenes
    if (scenes.isEmpty()) return emptyList()
    val config = CleanStreamSettings.current
    if (!config.aiScenesEnabled) return emptyList()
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

private fun PlayerRuntimeController.startCleanStreamAiScan(stream: String, headers: Map<String, String>) {
    cleanAiScanJob = launchCleanStream("cleanstream ai scenes") {
        val appContext = context.applicationContext
        if (currentPlaybackDurationMs() <= 0L && !waitForCleanStreamDuration()) {
            cleanDiag("AI scenes: no running time (live stream?); not read ahead")
            return@launchCleanStream
        }
        if (headers.isNotEmpty()) {
            cleanDiag("AI scenes: this stream needs request headers, so it can't be read ahead")
            return@launchCleanStream
        }
        val downloaded = withContext(Dispatchers.IO) { CleanStreamSceneModel.ensureDownloaded(appContext) }
        if (!downloaded) {
            cleanDiag("AI scenes: the scene model could not be downloaded (${CleanStreamSceneModel.lastError})")
            return@launchCleanStream
        }
        // Only software decoders: the TV's video decoder stays with the film
        val softwareOnly = MediaCodecSelector { mimeType, secure, tunneling ->
            MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling).filter { it.softwareOnly }
        }
        val extractor: ExperimentalFrameExtractor = try {
            withContext(Dispatchers.Main) {
                ExperimentalFrameExtractor(
                    appContext,
                    ExperimentalFrameExtractor.Configuration.Builder()
                        .setSeekParameters(SeekParameters.NEXT_SYNC)
                        .setMediaCodecSelector(softwareOnly)
                        .build(),
                ).also { it.setMediaItem(MediaItem.fromUri(stream), listOf(Presentation.createForHeight(FRAME_HEIGHT))) }
            }
        } catch (error: Throwable) {
            // Also a LinkageError: the frame reader is built for stock Media3 and this app's
            // player is a modified copy; a mismatch must turn the feature off, not close the app
            if (error is kotlinx.coroutines.CancellationException) throw error
            cleanDiag("AI scenes: the film reader can't start here (${error.javaClass.simpleName}: ${error.message?.take(120)})")
            com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled("AI scenes (reader)", RuntimeException(error))
            return@launchCleanStream
        }
        cleanDiag("AI scenes: on; reading the film up to ${CleanStreamSceneRules.LOOK_AHEAD_MS / 1000} s ahead")
        try {
            runCleanStreamAiScan(extractor)
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            cleanDiag("AI scenes: stopped (${error.javaClass.simpleName}: ${error.message?.take(120)})")
            com.nuvio.tv.core.cleanstream.CrashRecorder.recordHandled("AI scenes (reading)", RuntimeException(error))
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { runCatching { extractor.release() } }
        }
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

private suspend fun PlayerRuntimeController.runCleanStreamAiScan(extractor: ExperimentalFrameExtractor) {
    val appContext = context.applicationContext
    var cursor = cleanAiScanPositionMs
    var lastKeyFrameMs = -1L
    val exact = ArrayDeque<Long>()
    var failuresInRow = 0
    var reads = 0
    var readMsTotal = 0L
    var lastSceneCount = 0
    while (kotlinx.coroutines.currentCoroutineContext().isActive) {
        val position = cleanAiScanPositionMs
        val resumed = CleanStreamSceneRules.resumeFrom(cursor, position)
        if (resumed != cursor) {
            // A seek: start again from where playback is now
            cursor = resumed
            lastKeyFrameMs = -1L
            exact.clear()
        }
        val duration = currentPlaybackDurationMs()
        if (exact.isEmpty() && (CleanStreamSceneRules.aheadEnough(cursor, position) || (duration > 0 && cursor >= duration - 1_000L))) {
            delay(1_000L)
            continue
        }
        val exactAt = exact.removeFirstOrNull()
        val request = exactAt ?: cursor
        val started = SystemClock.elapsedRealtime()
        val frame = withTimeoutOrNull(READ_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                extractor.getFrame(request, if (exactAt != null) SeekParameters.EXACT else SeekParameters.NEXT_SYNC)
            }.awaitCleanFrame()
        }
        if (frame == null) {
            failuresInRow++
            if (failuresInRow >= 5) {
                cleanDiag("AI scenes: the film couldn't be read ahead (5 tries); stopped for this film")
                return
            }
            if (exactAt == null) cursor += CleanStreamSceneRules.STEP_MS
            continue
        }
        val scores = withContext(Dispatchers.Default) { CleanStreamSceneModel.score(appContext, frame.bitmap) }
        val readMs = SystemClock.elapsedRealtime() - started
        reads++
        readMsTotal += readMs
        val avgReadMs = readMsTotal / reads
        if (scores == null) {
            failuresInRow++
            if (CleanStreamSceneModel.loadFailed || failuresInRow >= 5) {
                cleanDiag("AI scenes: the scene model can't run on this device; stopped (${CleanStreamSceneModel.lastError})")
                return
            }
        } else {
            failuresInRow = 0
            val t = frame.presentationTimeMs
            synchronized(cleanAiSceneFrames) {
                if (cleanAiSceneFrames.none { it.positionMs == t }) cleanAiSceneFrames += AiSceneFrame(t, scores)
            }
        }
        if (reads == 5 && avgReadMs > TOO_SLOW_MS) {
            cleanDiag("AI scenes: reading is too slow on this TV (${avgReadMs} ms a picture); stopped for this film")
            return
        }
        if (exactAt == null) {
            val t = frame.presentationTimeMs
            // Key frames far apart: read the pictures in between too, if reading keeps up
            if (lastKeyFrameMs >= 0) exact.addAll(CleanStreamSceneRules.gapFill(lastKeyFrameMs, t, avgReadMs))
            lastKeyFrameMs = maxOf(lastKeyFrameMs, t)
            cursor = maxOf(t, request) + CleanStreamSceneRules.STEP_MS
        }
        val frames = synchronized(cleanAiSceneFrames) { cleanAiSceneFrames.toList() }
        val scenes = CleanStreamSceneRules.scenes(frames)
        cleanAiScenes = scenes
        if (scenes.size != lastSceneCount) {
            lastSceneCount = scenes.size
            scenes.lastOrNull()?.let { s ->
                cleanDiag("AI scenes: ${s.kind.id} ${formatDiagTime(s.startMs)}-${formatDiagTime(s.endMs)} (score %.2f; %d found, %d ms a picture)"
                    .format(java.util.Locale.US, s.peak, scenes.size, avgReadMs))
            }
        }
    }
}

/** Waits for a frame from the reader without blocking a thread. */
private suspend fun ListenableFuture<ExperimentalFrameExtractor.Frame>.awaitCleanFrame(): ExperimentalFrameExtractor.Frame =
    suspendCancellableCoroutine { cont ->
        addListener({
            try {
                cont.resume(get())
            } catch (e: ExecutionException) {
                cont.resumeWithException(e.cause ?: e)
            } catch (e: java.util.concurrent.CancellationException) {
                cont.cancel(e)
            }
        }, MoreExecutors.directExecutor())
        cont.invokeOnCancellation { cancel(false) }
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

/** For the sync report: what the AI found in this film. */
internal fun PlayerRuntimeController.cleanAiScenesSummary(): String {
    val scenes: List<AiScene> = cleanAiScenes
    val frames = cleanAiSceneFrames.size
    if (cleanAiScanStream == null) return "AI scenes: off"
    val byKind = scenes.groupingBy { it.kind.id }.eachCount()
    return "AI scenes: $frames pictures read, ${byKind["kissing"] ?: 0} kissing, ${byKind["nudity"] ?: 0} nudity, ${byKind["sex"] ?: 0} sex"
}
