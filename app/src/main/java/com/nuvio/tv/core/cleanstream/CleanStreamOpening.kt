package com.nuvio.tv.core.cleanstream

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * NuvioTv-Clean: when the opening animation plays (CleanStreamOpeningIntro; the owner's choice,
 * December 2026). Every time the app comes to the screen: at a fresh start and when the viewer
 * comes back from another app or the TV's home screen. Not after coming back from something this
 * app opened itself (an outside player, the update installer, a sign-in page, Android settings),
 * or an outside player's film would end with the intro, and not when the screen is redrawn for a
 * language change. No Android code: tested by CleanStreamOpeningTest.
 */
object CleanStreamOpening {
    /** A launch counts as the reason the app left the screen when the app is covered this soon after it. */
    const val OWN_LAUNCH_WINDOW_MS = 10_000L

    private val showing = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = showing

    private val openings = MutableStateFlow(0)
    /**
     * Counts each time the app really comes to the screen (whether or not the animation is on),
     * not a return from something it opened nor a redraw: the reminders window opens then.
     */
    val opens: StateFlow<Int> = openings

    private var ownLaunchAt = 0L
    private var skipNextStart = false

    /** This app is opening one of its own screens or another app (startActivity). */
    fun onOwnLaunch(nowMs: Long) {
        ownLaunchAt = nowMs
    }

    /** The app left the screen; [changingConfigurations]: it is only being redrawn (language). */
    fun onStop(nowMs: Long, changingConfigurations: Boolean) {
        skipNextStart = changingConfigurations ||
            (ownLaunchAt != 0L && nowMs - ownLaunchAt in 0..OWN_LAUNCH_WINDOW_MS)
        ownLaunchAt = 0L
    }

    /** The app came to the screen: start the opening when it is on and the rules allow it. */
    fun onStart(enabled: Boolean) {
        if (!skipNextStart) openings.value = openings.value + 1
        val play = enabled && !skipNextStart
        skipNextStart = false
        ownLaunchAt = 0L
        if (play) showing.value = true
    }

    /** Show it now (Settings, when it is turned on). */
    fun preview() {
        showing.value = true
    }

    /** The opening ended or the viewer pressed a button. */
    fun finish() {
        showing.value = false
    }
}
