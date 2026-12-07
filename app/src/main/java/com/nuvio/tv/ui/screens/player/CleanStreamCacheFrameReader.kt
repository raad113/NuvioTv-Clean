@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * NuvioTv-Clean: reads single pictures of the playing film from the player's disk cache,
 * for the AI scene filter (the owner's rule, December 2026: no second connection).
 *
 * A small paused ExoPlayer of its own, on its own thread, opens the stream through a
 * cache-only data source (PlayerMediaSourceFactory.cacheOnlySource: no upstream), so it
 * never touches the network and can only read what the film's player already downloaded.
 * Software decoders are used first, so the TV's video decoder stays with the film; only when
 * they can't decode the film is the TV's own decoder tried (see [open]). Audio and
 * subtitles are switched off. Each picture is a seek (to the next key frame, or exact) whose
 * first frame lands in an ImageReader; it is turned into a small RGB bitmap here.
 *
 * A read of data that isn't in the cache fails with a player error: [frameAt] then answers
 * [Result.NotCached] and the reader recovers, so the caller can wait and try again.
 */
internal class CleanStreamCacheFrameReader(
    private val context: Context,
    private val source: PlayerMediaSourceFactory.CacheOnlySource,
) {
    sealed class Result {
        class Frame(val positionMs: Long, val bitmap: Bitmap) : Result()
        /** The data for this moment isn't in the cache (yet). */
        object NotCached : Result()
        /** Something else went wrong (decoder, picture format, timeout). */
        class Failed(val reason: String) : Result()
        /**
         * The TV's decoder gave the previous picture again, not this moment's: nothing is known
         * about this moment (it must not count as a clean picture).
         */
        object Same : Result()
    }

    private var lastSignature: IntArray? = null

    private val thread = HandlerThread("cleanstream-ai-reader").apply { start() }
    private val handler = Handler(thread.looper)
    private val dispatcher = handler.asCoroutineDispatcher()
    private var player: ExoPlayer? = null
    private var reader: ImageReader? = null
    private var readerSize: Pair<Int, Int>? = null
    @Volatile private var playerError: PlaybackException? = null
    private var imageWaiter: ((Unit) -> Unit)? = null

    /** Why the reader last failed, for the sync report. */
    @Volatile var lastError: String? = null
        private set

    /** The reader uses the TV's (hardware) video decoder, not a software one. */
    @Volatile var usesHardware: Boolean = false
        private set

    /**
     * Opens the stream from the cache; false (with [lastError]) when it can't. Software
     * decoders by default; with [hardware], the TV's own decoders (used only when the
     * software one can't decode the film, e.g. 4K Dolby Vision: "Decoder failed:
     * c2.android.hevc.decoder", build 227). Dolby Vision is read as its HEVC picture.
     */
    suspend fun open(startPositionMs: Long = 0L, hardware: Boolean = false): Boolean = withContext(dispatcher) {
        playerError = null
        usesHardware = hardware
        val selector = MediaCodecSelector { mimeType, secure, tunneling ->
            if (mimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION) {
                emptyList() // the player then uses an HEVC/AVC decoder for the picture
            } else {
                MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
                    .filter { if (hardware) !it.softwareOnly else it.softwareOnly }
            }
        }
        val renderers = DefaultRenderersFactory(context).setMediaCodecSelector(selector)
        // A small buffer: the reader only ever needs the picture it seeks to
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000, 2_000, 250, 500)
            .build()
        val p = ExoPlayer.Builder(context, renderers)
            .setLooper(thread.looper)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(ProgressiveMediaSource.Factory(source.dataSourceFactory, DefaultExtractorsFactory()))
            .build()
        player = p
        p.volume = 0f
        p.playWhenReady = false
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        decoderName = null
        p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                this@CleanStreamCacheFrameReader.decoderName = decoderName
            }
        })
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playerError = error
                imageWaiter?.invoke(Unit)
            }
        })
        // The TV's decoder draws into OpenGL, never read straight from memory (build 231 crashed)
        grabber?.release()
        grabber = null
        if (hardware) {
            val g = CleanStreamGlFrameGrabber(handler)
            if (!runCatching { g.start() }.getOrDefault(false)) {
                runCatching { g.release() }
                lastError = "OpenGL couldn't be set up for the TV's decoder"
                return@withContext false
            }
            g.onFrame = { imageWaiter?.invoke(Unit) }
            grabber = g
            p.setVideoSurface(g.surface)
        }
        val item = MediaItem.Builder().setUri(source.url).apply {
            source.cacheKey?.let { setCustomCacheKey(it) }
        }.build()
        // Where the film plays now: the player downloaded that part (and the file's header and
        // index), not necessarily the start of the film
        p.setMediaItem(item, startPositionMs.coerceAtLeast(0L))
        p.prepare()
        val ready = withTimeoutOrNull(15_000L) { awaitReadyOrError(p) } ?: false
        if (!ready) {
            lastError = playerError?.let { describe(it) } ?: "the stream didn't open from the cache in 15 s"
            return@withContext false
        }
        val format = p.videoFormat
        if (format == null || format.width <= 0 || format.height <= 0) {
            lastError = "no video track"
            return@withContext false
        }
        aspect = format.width * (if (format.pixelWidthHeightRatio > 0f) format.pixelWidthHeightRatio else 1f) / format.height
        if (grabber == null) makeReader(format.width, format.height)
        true
    }

    /** Pictures from the TV's decoder, drawn small by the graphics chip (hardware only). */
    private var grabber: CleanStreamGlFrameGrabber? = null
    private var aspect = 16f / 9f

    private suspend fun awaitReadyOrError(p: ExoPlayer): Boolean = suspendCancellableCoroutine { cont ->
        if (p.playbackState == Player.STATE_READY) { cont.resume(true); return@suspendCancellableCoroutine }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && cont.isActive) { p.removeListener(this); cont.resume(true) }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (cont.isActive) { p.removeListener(this); cont.resume(false) }
            }
        }
        p.addListener(listener)
        cont.invokeOnCancellation { handler.post { p.removeListener(listener) } }
    }

    /** 10-bit pictures (HDR, Dolby Vision) the decoder won't hand over as 8-bit: read as P010. */
    private var useP010 = false

    /** Which decoder reads the pictures and in what form, for the sync report. */
    @Volatile var decoderName: String? = null
        private set
    val pictureFormat: String get() = when {
        grabber != null -> "drawn by the graphics chip"
        useP010 -> "10-bit"
        else -> "8-bit"
    }

    private fun makeReader(width: Int, height: Int) {
        reader?.close()
        val format = if (useP010 && android.os.Build.VERSION.SDK_INT >= 33) ImageFormat.YCBCR_P010 else ImageFormat.YUV_420_888
        val r = ImageReader.newInstance(width, height, format, 3)
        r.setOnImageAvailableListener({ imageWaiter?.invoke(Unit) }, handler)
        reader = r
        readerSize = width to height
        player?.setVideoSurface(r.surface)
    }

    /**
     * The picture at [positionMs] (the next key frame, or exactly there with [exact]), scaled
     * to [height] px high. Must not be asked for data the player hasn't downloaded: such a
     * read fails ([Result.NotCached]) and never goes to the network.
     */
    suspend fun frameAt(positionMs: Long, exact: Boolean, height: Int): Result = withContext(dispatcher) {
        val p = player ?: return@withContext Result.Failed("not open")
        // Recover after a cache miss: the player stops at an error until prepared again
        if (playerError != null) {
            playerError = null
            p.prepare()
        }
        grabber?.let { g -> return@withContext frameFromGrabber(p, g, positionMs, exact, height) }
        drainImages()
        p.setSeekParameters(if (exact) SeekParameters.EXACT else SeekParameters.NEXT_SYNC)
        p.seekTo(positionMs)
        val image = withTimeoutOrNull(8_000L) { awaitImage() }
        playerError?.let { error ->
            image?.close()
            return@withContext if (isCacheMiss(error)) Result.NotCached else Result.Failed(describe(error))
        }
        if (image == null) return@withContext Result.Failed("no picture within 8 s")
        try {
            val position = p.currentPosition
            Result.Frame(position, yuvToBitmap(image, height))
        } catch (error: Exception) {
            Result.Failed("picture: ${error.javaClass.simpleName}: ${error.message?.take(100)}")
        } finally {
            image.close()
        }
    }

    /** [frameAt] with the TV's decoder: wait for its next picture and have OpenGL draw it small. */
    private suspend fun frameFromGrabber(p: ExoPlayer, g: CleanStreamGlFrameGrabber, positionMs: Long, exact: Boolean, height: Int): Result {
        g.drain()
        val before = g.framesDrawn
        p.setSeekParameters(if (exact) SeekParameters.EXACT else SeekParameters.NEXT_SYNC)
        p.seekTo(positionMs)
        val drawn = withTimeoutOrNull(8_000L) {
            while (g.framesDrawn <= before && playerError == null) {
                suspendCancellableCoroutine<Unit> { cont ->
                    imageWaiter = { if (cont.isActive) cont.resume(Unit) }
                    cont.invokeOnCancellation { imageWaiter = null }
                }
                imageWaiter = null
            }
            true
        } ?: false
        playerError?.let { error ->
            return if (isCacheMiss(error)) Result.NotCached else Result.Failed(describe(error))
        }
        if (!drawn) return Result.Failed("no picture within 8 s")
        return try {
            var bitmap = g.read(height, aspect) ?: return Result.Failed("picture: OpenGL couldn't read it")
            // NuvioTv-Clean: the same picture as last time means a late picture from the previous
            // read was taken for this one. In Troy (build 243) runs of three pictures 2-3 s apart
            // had exactly the same scores, and a nudity shot at 7:13 was scored as the clean shot
            // before it, so the blur lifted. Wait briefly for this moment's own picture; if none
            // comes, this moment stays unknown instead of "clean".
            var signature = signatureOf(bitmap)
            if (lastSignature?.contentEquals(signature) == true) {
                val seen = g.framesDrawn
                withTimeoutOrNull(2_000L) {
                    while (g.framesDrawn <= seen && playerError == null) {
                        suspendCancellableCoroutine<Unit> { cont ->
                            imageWaiter = { if (cont.isActive) cont.resume(Unit) }
                            cont.invokeOnCancellation { imageWaiter = null }
                        }
                        imageWaiter = null
                    }
                }
                if (g.framesDrawn > seen) {
                    g.read(height, aspect)?.let { again ->
                        bitmap.recycle()
                        bitmap = again
                        signature = signatureOf(again)
                    }
                }
                if (lastSignature?.contentEquals(signature) == true) {
                    bitmap.recycle()
                    return Result.Same
                }
            }
            lastSignature = signature
            Result.Frame(p.currentPosition, bitmap)
        } catch (error: Exception) {
            Result.Failed("picture: ${error.javaClass.simpleName}: ${error.message?.take(100)}")
        }
    }

    /** A sample of the picture's pixels (every 8th in each direction), to spot a repeated picture. */
    private fun signatureOf(bitmap: Bitmap): IntArray {
        val step = 8
        val w = bitmap.width
        val h = bitmap.height
        val out = IntArray(((w + step - 1) / step) * ((h + step - 1) / step))
        var i = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                out[i++] = bitmap.getPixel(x, y)
                x += step
            }
            y += step
        }
        return out
    }

    private suspend fun awaitImage(): Image? {
        while (true) {
            acquire()?.let { return it }
            if (playerError != null) return null
            suspendCancellableCoroutine<Unit> { cont ->
                imageWaiter = { if (cont.isActive) cont.resume(Unit) }
                cont.invokeOnCancellation { imageWaiter = null }
            }
            imageWaiter = null
        }
    }

    /**
     * The newest picture, or null. Some decoders hand over pictures a little larger than the
     * video (rows padded to 16); Android then refuses them, naming the real size, and the
     * reader is made again at that size.
     */
    private fun acquire(): Image? {
        val r = reader ?: return null
        return try {
            r.acquireLatestImage()
        } catch (error: RuntimeException) {
            // Wrong size (rows padded to 16): made again at the size Android names
            val size = Regex("(\\d+)x(\\d+)").find(error.message.orEmpty())
            val w = size?.groupValues?.get(1)?.toIntOrNull()
            val h = size?.groupValues?.get(2)?.toIntOrNull()
            if (w != null && h != null && (w to h) != readerSize) {
                makeReader(w, h)
            } else if (!useP010 && android.os.Build.VERSION.SDK_INT >= 33) {
                // Wrong format: a 10-bit picture (HDR, Dolby Vision) that isn't given as 8-bit
                useP010 = true
                readerSize?.let { (rw, rh) -> makeReader(rw, rh) }
            } else {
                lastError = "picture: ${error.javaClass.simpleName}: ${error.message?.take(100)}"
            }
            null
        }
    }

    private fun drainImages() {
        while (true) {
            val image = runCatching { reader?.acquireLatestImage() }.getOrNull() ?: return
            image.close()
        }
    }

    /** YUV 4:2:0 to a small RGB bitmap [height] px high, sampling only the pixels it needs. */
    private fun yuvToBitmap(image: Image, height: Int): Bitmap {
        val crop = image.cropRect
        val srcW = crop.width()
        val srcH = crop.height()
        val outH = height.coerceAtMost(srcH)
        val outW = (srcW.toLong() * outH / srcH).toInt().coerceAtLeast(1)
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        val yBuf = y.buffer
        val uBuf = u.buffer
        val vBuf = v.buffer
        // 10-bit (P010): two bytes a sample, the value in the high bits, so the second
        // (little-endian high) byte is the 8-bit value
        val hi = if (useP010 || y.pixelStride == 2) 1 else 0
        val pixels = IntArray(outW * outH)
        for (oy in 0 until outH) {
            val sy = crop.top + (oy.toLong() * srcH / outH).toInt()
            val cy = sy / 2
            for (ox in 0 until outW) {
                val sx = crop.left + (ox.toLong() * srcW / outW).toInt()
                val cx = sx / 2
                val yy = (yBuf.get(sy * y.rowStride + sx * y.pixelStride + hi).toInt() and 0xFF) - 16
                val uu = (uBuf.get(cy * u.rowStride + cx * u.pixelStride + hi).toInt() and 0xFF) - 128
                val vv = (vBuf.get(cy * v.rowStride + cx * v.pixelStride + hi).toInt() and 0xFF) - 128
                // BT.709 limited range (most HD films)
                val c = 1.164f * yy
                val r = (c + 1.793f * vv).toInt().coerceIn(0, 255)
                val g = (c - 0.213f * uu - 0.533f * vv).toInt().coerceIn(0, 255)
                val b = (c + 2.112f * uu).toInt().coerceIn(0, 255)
                pixels[oy * outW + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    /** A read the cache couldn't answer: the cache-only source has nothing behind it. */
    private fun isCacheMiss(error: PlaybackException): Boolean {
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED) return true
        var cause: Throwable? = error.cause
        while (cause != null) {
            if (cause is java.io.IOException) return true
            cause = cause.cause
        }
        return false
    }

    private fun describe(error: PlaybackException): String =
        "${error.errorCodeName}: ${(error.cause?.message ?: error.message)?.take(100)}"

    /** Closes the player only (after a failed [open]), so [open] can be tried again. */
    suspend fun closePlayer() = withContext(dispatcher) {
        runCatching { player?.release() }
        player = null
        runCatching { grabber?.release() }
        grabber = null
        runCatching { reader?.close() }
        reader = null
    }

    fun release() {
        handler.post {
            runCatching { player?.release() }
            player = null
            runCatching { grabber?.release() }
            grabber = null
            runCatching { reader?.close() }
            reader = null
            thread.quitSafely()
        }
    }
}
