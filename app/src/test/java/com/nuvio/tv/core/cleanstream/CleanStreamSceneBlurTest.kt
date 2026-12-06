package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanStreamSceneBlurTest {
    private fun frames(vararg nudity: Float, stepMs: Long = 2_000L, fromMs: Long = 0L) =
        nudity.mapIndexed { i, v -> AiSceneFrame(fromMs + i * stepMs, mapOf(AiSceneKind.NUDITY to v)) }

    private val nudity = setOf(AiSceneKind.NUDITY)

    @Test
    fun cutawayToSomeoneTalkingIsNotBlurred() {
        // nude, nude, talking, talking, nude, nude, clean, clean
        val f = frames(0f, 0.9f, 0.9f, 0.1f, 0.1f, 0.9f, 0.9f, 0.1f, 0.1f)
        val scenes = CleanStreamSceneRules.scenes(f)
        assertEquals(1, scenes.size) // one scene, joined across the cutaway
        val spans = CleanStreamSceneRules.blurSpans(f, scenes, nudity)
        assertEquals(listOf(1L to 6_000L, 8_001L to 14_000L), spans)
    }

    @Test
    fun oneCleanLookingPictureKeepsTheBlur() {
        val f = frames(0f, 0.9f, 0.2f, 0.9f, 0.1f, 0.1f)
        val spans = CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), nudity)
        assertEquals(listOf(1L to 8_000L), spans)
    }

    @Test
    fun fromTheScreenTheNewestPartStaysOpen() {
        // Pictures once a second; the newest one is clean but not yet confirmed by a second
        val f = frames(0f, 0.9f, 0.9f, 0.1f, stepMs = 1_000L)
        val spans = CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), nudity, openEnded = true, tailMs = 2_500L)
        assertEquals(listOf(1L to 5_500L), spans)
    }

    @Test
    fun allowedKindsAreNotBlurred() {
        val f = frames(0f, 0.9f, 0.9f, 0.1f, 0.1f)
        assertEquals(emptyList<Pair<Long, Long>>(),
            CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), setOf(AiSceneKind.KISSING)))
    }

    @Test
    fun fasterPicturesDontLiftTheBlurSooner() {
        // From the screen near a scene: pictures every half second; the blur lifts only once
        // clean pictures span at least a second
        val f = frames(0f, 0.9f, 0.9f, 0.1f, 0.1f, 0.1f, 0.1f, stepMs = 500L)
        val spans = CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), nudity, minCleanMs = 1_000L)
        assertEquals(listOf(1L to 1_500L), spans)
    }
}
