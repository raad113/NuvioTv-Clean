package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.media.MediaPlayer
import com.nuvio.tv.R

/**
 * NuvioTv-Clean: the welcome sound with the welcome animation after a correct PIN.
 * The viewer chooses it in Settings > Nuvio Clean: the "logo reveal" sound by default
 * (the owner's pick, December 2026; original, tools/make_logo_welcome_sound.py, timed to
 * the welcome animation), the first chime, or off.
 */
object CleanStreamWelcomeSound {
    /** In the order the settings row cycles through. */
    val STYLES = listOf("logo", "chime", "off")

    fun next(style: String): String = STYLES[(STYLES.indexOf(style).coerceAtLeast(0) + 1) % STYLES.size]

    fun label(style: String): String = when (style) {
        "logo" -> CleanText.t("Shimmer", "لمعة")
        "chime" -> CleanText.t("Chime", "نغمة")
        else -> CleanText.t("Off", "إيقاف")
    }

    private fun resource(style: String): Int? = when (style) {
        "logo" -> R.raw.nuvio_clean_welcome_logo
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
