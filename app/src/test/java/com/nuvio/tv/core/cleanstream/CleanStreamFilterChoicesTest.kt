package com.nuvio.tv.core.cleanstream

import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Kind
import com.nuvio.tv.core.cleanstream.CleanStreamFilterChoices.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CleanStreamFilterChoicesTest {
    private val defaults = mapOf("nudity" to "high", "sex" to "high", "violence" to "medium",
        "language" to "high", "drugs" to "off", "fear" to "off")

    private fun modes(vararg pairs: Pair<Kind, Mode>) =
        Kind.entries.associateWith { Mode.ALLOW } + pairs.toMap()

    @Test fun kissingAllowedSexSkippedIsMedium() {
        val levels = CleanStreamFilterChoices.toLevels(modes(Kind.SEX to Mode.SKIP, Kind.NUDITY to Mode.ASK), defaults, defaults)
        assertEquals("medium", levels["sex"])
        assertEquals("high", levels["nudity"])
        assertEquals("off", levels["violence"])
        assertEquals("off", levels["language"])
    }

    @Test fun askedKindsAreOnAndListed() {
        val m = modes(Kind.KISSING to Mode.ASK, Kind.SEX to Mode.SKIP, Kind.VIOLENCE to Mode.ASK, Kind.LANGUAGE to Mode.SKIP)
        val levels = CleanStreamFilterChoices.toLevels(m, defaults, defaults)
        assertEquals("high", levels["sex"])
        assertEquals("medium", levels["violence"])
        val ask = CleanStreamFilterChoices.askKinds(m)
        assertEquals(setOf("KISSING", "VIOLENCE"), ask)
        assertEquals(m, CleanStreamFilterChoices.fromSettings(levels, ask))
    }

    @Test fun defaultsRoundTrip() {
        for (adults in listOf(true, false)) {
            val m = CleanStreamFilterChoices.defaults(adults)
            val levels = CleanStreamFilterChoices.toLevels(m, defaults, defaults)
            assertEquals(m, CleanStreamFilterChoices.fromSettings(levels, CleanStreamFilterChoices.askKinds(m)))
        }
        assertEquals(Mode.ASK, CleanStreamFilterChoices.defaults(true)[Kind.NUDITY])
        assertEquals(Mode.SKIP, CleanStreamFilterChoices.defaults(false)[Kind.NUDITY])
        assertEquals(Mode.SKIP, CleanStreamFilterChoices.defaults(true)[Kind.LANGUAGE])
    }

    @Test fun cyclesAndLanguageNeverAsks() {
        var m = CleanStreamFilterChoices.defaults(false)
        m = CleanStreamFilterChoices.next(m, Kind.NUDITY); assertEquals(Mode.ASK, m[Kind.NUDITY])
        m = CleanStreamFilterChoices.next(m, Kind.NUDITY); assertEquals(Mode.ALLOW, m[Kind.NUDITY])
        m = CleanStreamFilterChoices.next(m, Kind.NUDITY); assertEquals(Mode.SKIP, m[Kind.NUDITY])
        m = CleanStreamFilterChoices.next(m, Kind.LANGUAGE); assertEquals(Mode.ALLOW, m[Kind.LANGUAGE])
        m = CleanStreamFilterChoices.next(m, Kind.LANGUAGE); assertEquals(Mode.SKIP, m[Kind.LANGUAGE])
    }

    @Test fun kissingFollowsSex() {
        var m = CleanStreamFilterChoices.defaults(false)
        m = CleanStreamFilterChoices.next(m, Kind.SEX) // ask
        m = CleanStreamFilterChoices.next(m, Kind.SEX) // allow
        assertEquals(Mode.ALLOW, m[Kind.SEX]); assertEquals(Mode.ALLOW, m[Kind.KISSING])
        m = CleanStreamFilterChoices.next(m, Kind.KISSING) // skip -> sex skip too
        assertEquals(Mode.SKIP, m[Kind.KISSING]); assertEquals(Mode.SKIP, m[Kind.SEX])
    }

    @Test fun sceneKinds() {
        assertEquals(Kind.KISSING, CleanStreamFilterChoices.kindOf("sex", "low"))
        assertEquals(Kind.SEX, CleanStreamFilterChoices.kindOf("sex", "high"))
        assertEquals(Kind.NUDITY, CleanStreamFilterChoices.kindOf("nudity", null))
        assertNull(CleanStreamFilterChoices.kindOf("scene", null))
    }
}
