package com.nuvio.tv.core.cleanstream

import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanStreamFilterChoicesTest {
    private val defaults = mapOf("nudity" to "high", "sex" to "high", "violence" to "medium",
        "language" to "high", "drugs" to "off", "fear" to "off")

    @Test fun kissingAllowedSexSkippedIsMedium() {
        val levels = CleanStreamFilterChoices.toLevels(setOf(Kind.SEX, Kind.NUDITY), defaults, defaults)
        assertEquals("medium", levels["sex"])
        assertEquals("high", levels["nudity"])
        assertEquals("off", levels["violence"])
        assertEquals("off", levels["language"])
    }

    @Test fun bothSkippedIsHighAndRoundTrips() {
        val skip = CleanStreamFilterChoices.defaults
        val levels = CleanStreamFilterChoices.toLevels(skip, defaults, defaults)
        assertEquals("high", levels["sex"])
        assertEquals("medium", levels["violence"]) // keeps the level it had
        assertEquals(skip, CleanStreamFilterChoices.fromLevels(levels))
    }

    @Test fun turningOnAnOffFilterUsesAtLeastMedium() {
        val levels = CleanStreamFilterChoices.toLevels(setOf(Kind.DRUGS, Kind.FEAR), defaults, defaults)
        assertEquals("medium", levels["drugs"])
        assertEquals("medium", levels["fear"])
        assertEquals("off", levels["sex"])
    }

    @Test fun readsTodaysLevels() {
        val skip = CleanStreamFilterChoices.fromLevels(defaults)
        assertEquals(CleanStreamFilterChoices.defaults, skip)
        val adult = CleanStreamFilterChoices.fromLevels(mapOf("sex" to "medium", "nudity" to "low"))
        assertTrue(Kind.SEX in adult)
        assertFalse(Kind.KISSING in adult)
        assertTrue(Kind.NUDITY in adult)
    }

    @Test fun kissingFollowsSex() {
        var skip = CleanStreamFilterChoices.defaults
        skip = CleanStreamFilterChoices.toggle(skip, Kind.SEX)
        assertFalse(Kind.SEX in skip); assertFalse(Kind.KISSING in skip)
        skip = CleanStreamFilterChoices.toggle(skip, Kind.KISSING)
        assertTrue(Kind.SEX in skip); assertTrue(Kind.KISSING in skip)
        skip = CleanStreamFilterChoices.toggle(skip, Kind.KISSING)
        assertTrue(Kind.SEX in skip); assertFalse(Kind.KISSING in skip)
    }
}
