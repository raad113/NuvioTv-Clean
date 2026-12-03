package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.media.MediaPlayer
import com.nuvio.tv.R

/**
 * NuvioTv-Clean: the welcome sound with the curtain animation after a correct PIN.
 * The viewer chooses it in Settings > Nuvio Clean (December 2026, the owner's request
 * for something Saudi). All four are original, made by code for Nuvio Clean
 * (tools/make_saudi_welcome.py for the three Saudi ones), 3.2 s, timed to the curtains.
 */
object CleanStreamWelcomeSound {
    /** In the order the settings row cycles through. */
    val STYLES = listOf("oud", "ardah", "khaleeji", "chime", "off")

    fun next(style: String): String = STYLES[(STYLES.indexOf(style).coerceAtLeast(0) + 1) % STYLES.size]

    fun label(style: String): String = when (style) {
        "oud" -> CleanText.t("Oud", "عود")
        "ardah" -> CleanText.t("Ardah drums", "طبول العرضة")
        "khaleeji" -> CleanText.t("Khaleeji", "خليجي")
        "chime" -> CleanText.t("Chime", "نغمة")
        else -> CleanText.t("Off", "إيقاف")
    }

    private fun resource(style: String): Int? = when (style) {
        "oud" -> R.raw.nuvio_clean_welcome_oud
        "ardah" -> R.raw.nuvio_clean_welcome_ardah
        "khaleeji" -> R.raw.nuvio_clean_welcome_khaleeji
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
