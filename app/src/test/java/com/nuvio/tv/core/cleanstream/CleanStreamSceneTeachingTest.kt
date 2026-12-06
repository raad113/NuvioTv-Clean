package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanStreamSceneTeachingTest {
    private fun frame(t: Long, nudity: Float = 0f) =
        TeachFrame(t, listOf(CleanStreamSceneTeaching.quantize(FloatArray(512) { 0.01f })), mapOf(AiSceneKind.NUDITY to nudity))

    @Test
    fun quantizedValuesComeBack() {
        val v = FloatArray(512) { i -> ((i % 7) - 3) / 10f }
        val t = CleanStreamSceneTeaching.quantize(v)
        for (i in v.indices) assertEquals(v[i], t.q[i] / 127f * t.scale, 0.003f)
    }

    @Test
    fun kindsFromSkipData() {
        assertEquals("kissing", CleanStreamSceneTeaching.labelFor("sex", "low"))
        assertEquals("sex", CleanStreamSceneTeaching.labelFor("sex", "high"))
        assertEquals("nudity", CleanStreamSceneTeaching.labelFor("nudity", "medium"))
        assertNull(CleanStreamSceneTeaching.labelFor("violence", "high"))
    }

    @Test
    fun picksSpreadPicturesInsideTheMoment() {
        val frames = (0L..120_000L step 2_000L).map { frame(it) }
        val picked = CleanStreamSceneTeaching.pick(frames, 10_000L, 70_000L)
        assertEquals(CleanStreamSceneTeaching.MAX_FRAMES, picked.size)
        assertTrue(picked.all { it.positionMs in 11_000L..69_000L })
        // A short moment keeps its ends
        assertEquals(listOf(10_000L, 12_000L), CleanStreamSceneTeaching.pick(frames, 10_000L, 13_000L).map { it.positionMs })
    }

    @Test
    fun cleanMomentsAreFarFromScenesAndNotFlagged() {
        val frames = (0L..600_000L step 2_000L).map { frame(it, nudity = if (it == 500_000L) 0.9f else 0f) }
        val scenes = listOf(200_000L to 230_000L)
        // The newest clean picture behind the screen, skipping the flagged one at 500 s
        assertEquals(498_000L, CleanStreamSceneTeaching.backgroundPick(frames, scenes, positionMs = 501_000L)?.positionMs)
        // Near a scene: only pictures at least 90 s before it qualify
        assertEquals(110_000L, CleanStreamSceneTeaching.backgroundPick(frames, scenes, positionMs = 250_000L)?.positionMs)
    }
}
