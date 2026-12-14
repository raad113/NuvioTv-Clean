package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CleanStreamOpeningTest {
    private val o = CleanStreamOpening

    @Before
    fun reset() {
        // A clean state: a plain start with the setting off clears the rules, then hide it
        o.onStart(enabled = false)
        o.finish()
    }

    @Test
    fun playsAtAFreshStart() {
        o.onStart(enabled = true)
        assertTrue(o.visible.value)
    }

    @Test
    fun neverPlaysWhenTurnedOff() {
        o.onStart(enabled = false)
        assertFalse(o.visible.value)
    }

    @Test
    fun playsAgainWhenComingBackFromAnotherApp() {
        o.onStart(enabled = true)
        o.finish()
        o.onStop(nowMs = 50_000, changingConfigurations = false)
        o.onStart(enabled = true)
        assertTrue(o.visible.value)
    }

    @Test
    fun notAfterComingBackFromSomethingTheAppOpened() {
        o.onOwnLaunch(nowMs = 10_000)
        o.onStop(nowMs = 10_400, changingConfigurations = false)
        o.onStart(enabled = true)
        assertFalse(o.visible.value)
    }

    @Test
    fun anOldLaunchDoesNotStopTheNextOpening() {
        // Something opened long before the viewer pressed Home (a dialog that never covered the app)
        o.onOwnLaunch(nowMs = 10_000)
        o.onStop(nowMs = 10_000 + CleanStreamOpening.OWN_LAUNCH_WINDOW_MS + 1, changingConfigurations = false)
        o.onStart(enabled = true)
        assertTrue(o.visible.value)
    }

    @Test
    fun onlyOneReturnIsSkipped() {
        o.onOwnLaunch(nowMs = 10_000)
        o.onStop(nowMs = 10_500, changingConfigurations = false)
        o.onStart(enabled = true)
        o.onStop(nowMs = 90_000, changingConfigurations = false)
        o.onStart(enabled = true)
        assertTrue(o.visible.value)
    }

    @Test
    fun countsRealOpeningsOnlyForTheRemindersWindow() {
        val before = o.opens.value
        o.onStart(enabled = false)               // an opening even with the animation off
        o.onOwnLaunch(nowMs = 1_000)
        o.onStop(nowMs = 1_200, changingConfigurations = false)
        o.onStart(enabled = true)                // back from something the app opened: not counted
        o.onStop(nowMs = 9_000, changingConfigurations = true)
        o.onStart(enabled = true)                // a redraw: not counted
        assertTrue(o.opens.value == before + 1)
    }

    @Test
    fun notWhenTheScreenIsRedrawnForALanguageChange() {
        o.onStop(nowMs = 20_000, changingConfigurations = true)
        o.onStart(enabled = true)
        assertFalse(o.visible.value)
    }
}
