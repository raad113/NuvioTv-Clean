package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecList
import android.os.Build
import android.view.Display

/**
 * NuvioTv-Clean: what this TV can show, for "Best for this TV" (CleanStreamBestCopy):
 * the screen's largest picture size, HDR10 and Dolby Vision on the screen, and whether
 * the video decoders can play 4K HEVC and AV1. Worked out once and kept.
 */
object CleanStreamDeviceCaps {
    @Volatile private var cached: CleanStreamBestCopy.Caps? = null

    fun get(context: Context): CleanStreamBestCopy.Caps {
        cached?.let { return it }
        val caps = runCatching { detect(context.applicationContext) }.getOrElse { CleanStreamBestCopy.Caps() }
        cached = caps
        return caps
    }

    private fun detect(context: Context): CleanStreamBestCopy.Caps {
        val display = (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
        // The largest mode the screen offers (a 4K TV lists 2160 even while it runs at 1080)
        val maxHeight = display?.supportedModes?.maxOfOrNull { minOf(it.physicalHeight, it.physicalWidth) }
            ?.takeIf { it > 0 } ?: 1080
        @Suppress("DEPRECATION")
        val hdrTypes = display?.hdrCapabilities?.supportedHdrTypes?.toSet().orEmpty()
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
        fun decodes(mime: String, width: Int, height: Int): Boolean = codecs.any { info ->
            info.supportedTypes.any { it.equals(mime, ignoreCase = true) } && runCatching {
                info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(width, height) == true
            }.getOrDefault(false)
        }
        val hasDvDecoder = codecs.any { info -> info.supportedTypes.any { it.equals("video/dolby-vision", ignoreCase = true) } }
        return CleanStreamBestCopy.Caps(
            maxHeight = maxHeight,
            hevc4k = decodes("video/hevc", 3840, 2160),
            av1 = Build.VERSION.SDK_INT >= 29 && decodes("video/av01", 1920, 1080),
            hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in hdrTypes,
            dolbyVision = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in hdrTypes && hasDvDecoder,
        )
    }
}
