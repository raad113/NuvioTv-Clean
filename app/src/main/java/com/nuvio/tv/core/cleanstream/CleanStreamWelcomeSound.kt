package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.media.MediaPlayer
import com.nuvio.tv.R

/**
 * NuvioTv-Clean: the welcome sound with the curtain animation after a correct PIN.
 * The viewer chooses it in Settings > Nuvio Clean. Off by default: the owner did not
 * like the chime or the Saudi-style sounds tried in December 2026 and will provide one
 * (add it to STYLES, label() and resource()). Sounds are 3.2 s, timed to the curtains.
 */
object CleanStreamWelcomeSound {
    /** In the order the settings row cycles through. */
    val STYLES = listOf("off", "chime")

    fun next(style: String): String = STYLES[(STYLES.indexOf(style).coerceAtLeast(0) + 1) % STYLES.size]

    fun label(style: String): String = when (style) {
        "chime" -> CleanText.t("Chime", "نغمة")
        else -> CleanText.t("Off", "إيقاف")
    }

    private fun resource(style: String): Int? = when (style) {
        "chime" -> R.raw.nuvio_clean_welcome
        else -> null
    }

    private var current: MediaPlayer? = null

    /** Play [style] at a gentle volume; a new sound stops the one still playing (settings preview). */
    fun play(context: Context, style: String) {
        runCatching { current?.release() }
        current = null
        val res = resource(style) ?: return
        current = runCatching {
            MediaPlayer.create(context.applicationContext, res)?.apply {
                setVolume(0.7f, 0.7f)
                setOnCompletionListener { player ->
                    player.release()
                    if (current === player) current = null
                }
                start()
            }
        }.getOrNull()
    }
}
