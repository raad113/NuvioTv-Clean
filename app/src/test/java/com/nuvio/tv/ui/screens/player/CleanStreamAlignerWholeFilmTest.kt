package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.TimingRef
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * The English subtitle fetched in the background against a copy whose built-in
 * subtitle is in another language: lines are split differently, so fewer than half
 * line up near any one moment, but one shift fits the whole film.
 */
class CleanStreamAlignerWholeFilmTest {
    private fun englishCues(seed: Int): List<Pair<Long, Long>> {
        val r = Random(seed)
        var t = 60_000L
        return List(900) {
            t += 2_000L + r.nextLong(0, 3_000L)
            t to t + 1_500L
        }
    }

    /** Another language's lines for the same speech: shifted, about 45 % dropped, some split, some extra. */
    private fun otherLanguage(english: List<Pair<Long, Long>>, shiftMs: Long, seed: Int): List<Pair<Long, Long>> {
        val r = Random(seed)
        val out = mutableListOf<Pair<Long, Long>>()
        for ((s, e) in english) {
            if (r.nextDouble() < 0.45) continue
            val start = s + shiftMs + r.nextLong(-150, 150)
            out += start to e + shiftMs
            if (r.nextDouble() < 0.3) out += (start + 1_200L) to (start + 2_400L)
            if (r.nextDouble() < 0.2) out += (start + 700L + r.nextLong(0, 900)) to (start + 1_900L)
        }
        return out.sortedBy { it.first }
    }

    private fun ref(cues: List<Pair<Long, Long>>) = TimingRef("subtitle", null, cues)

    @Test fun findsOneShiftForTheWholeFilm() {
        val english = englishCues(1)
        val local = otherLanguage(english, 2_500L, 2)
        val t = CleanStreamAligner.wholeFilmTransform(ref(local), ref(english))
        assertNotNull(t)
        assertTrue("offset ${t!!.offsetMs}", abs(t.offsetMs - 2_500L) <= 300L)
        assertTrue(abs(t.scale - 1.0) < 0.001)
    }

    @Test fun findsAFrameRateChange() {
        val english = englishCues(3)
        val scaled = english.map { (s, e) -> (s * 23.976 / 25.0).toLong() to (e * 23.976 / 25.0).toLong() }
        val local = otherLanguage(scaled, -4_000L, 4)
        val t = CleanStreamAligner.wholeFilmTransform(ref(local), ref(english))
        assertNotNull(t)
        assertTrue(abs(t!!.scale - 23.976 / 25.0) < 0.001)
    }

    @Test fun unrelatedFilmsDontMatch() {
        val t = CleanStreamAligner.wholeFilmTransform(ref(englishCues(5)), ref(englishCues(6)))
        assertNull(t)
    }
}
