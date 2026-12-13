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

    private fun at(vararg pairs: Pair<Long, Float>) = pairs.map { (t, v) -> AiSceneFrame(t, mapOf(AiSceneKind.SEX to v)) }

    @Test
    fun aGapWithNoPictureInTheMiddleOfAScenStaysBlurred() {
        // Troy 6:49-7:09 (build 238): sparse key frames, 10 s without a picture between two sure ones
        val f = at(0L to 0.07f, 7_200L to 0.97f, 17_600L to 0.99f, 20_100L to 0.05f, 24_300L to 0.04f)
        val spans = CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), setOf(AiSceneKind.SEX))
        assertEquals(1, spans.size)
        assertEquals(20_100L, spans[0].second)
    }

    @Test
    fun aCleanPictureInTheGapStillLiftsTheBlur() {
        // Each part has two pictures: one sex picture alone is never a scene (Clayface)
        val f = at(0L to 0.07f, 7_200L to 0.97f, 8_600L to 0.97f, 10_000L to 0.03f, 12_000L to 0.03f, 17_600L to 0.99f, 18_900L to 0.99f, 20_100L to 0.05f, 24_300L to 0.04f)
        val spans = CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), setOf(AiSceneKind.SEX))
        assertEquals(2, spans.size)
    }

    @Test
    fun readingBehindKeepsTheNewestPartOpen() {
        // From the disk cache with the reader just behind: the newest picture is flagged, so the
        // blur stays until clean pictures come (it flickered off and on, Troy 7:29, build 238)
        val f = at(0L to 0.05f, 2_400L to 0.97f, 4_700L to 0.97f)
        val spans = CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), setOf(AiSceneKind.SEX), openEnded = true, tailMs = 15_000L)
        assertEquals(listOf(1L to 19_700L), spans)
    }

    @Test
    fun readingAheadKeepsTheBlurThroughCleanLookingCloseUps() {
        // Troy, build 245: sex at 6:56 and 7:06, faces at 7:09, 7:13, 7:21 (scored clean), sex again from 7:26
        val sex = setOf(AiSceneKind.SEX)
        fun p(sec: Double, v: Float) = AiSceneFrame((sec * 1000).toLong(), mapOf(AiSceneKind.SEX to v))
        val f = listOf(
            p(408.9, 0.05f), p(416.1, 0.97f), p(426.5, 0.99f), p(429.0, 0.05f), p(433.2, 0.04f),
            p(441.3, 0.05f), p(446.4, 0.97f), p(451.0, 0.97f), p(457.3, 0.99f), p(461.5, 0f), p(465.7, 0f),
            p(468.0, 0f), p(490.0, 0f),
        )
        val scenes = CleanStreamSceneRules.scenes(f)
        val joined = CleanStreamSceneRules.blurSpans(f, scenes, sex, openEnded = true, tailMs = 15_000L, joinMs = CleanStreamSceneRules.JOIN_AHEAD_MS)
        assertEquals(1, joined.size)
        assertEquals(true, joined[0].first <= 416_100L && joined[0].second >= 461_500L)
        // Without joining, the close-ups lifted the blur
        val split = CleanStreamSceneRules.blurSpans(f, scenes, sex, openEnded = true, tailMs = 15_000L)
        assertEquals(2, split.size)
    }

    @Test
    fun readingAheadKeepsTheNewestPartUntilThePicturesAreFarEnoughPast() {
        val sex = setOf(AiSceneKind.SEX)
        fun p(sec: Int, v: Float) = AiSceneFrame(sec * 1000L, mapOf(AiSceneKind.SEX to v))
        // Clean pictures after the scene, but only 6 s of them so far: the next part may still come
        val f = listOf(p(0, 0f), p(2, 0.9f), p(4, 0.9f), p(6, 0f), p(8, 0f), p(10, 0f), p(12, 0f))
        val spans = CleanStreamSceneRules.blurSpans(f, CleanStreamSceneRules.scenes(f), sex, openEnded = true, tailMs = 15_000L, joinMs = 15_000L)
        assertEquals(listOf(1L to 14_000L), spans)
        // Once the pictures are 15 s past, it ends at the first clean picture
        val later = f + listOf(p(16, 0f), p(20, 0f), p(22, 0f))
        assertEquals(listOf(1L to 6_000L), CleanStreamSceneRules.blurSpans(later, CleanStreamSceneRules.scenes(later), sex, openEnded = true, tailMs = 15_000L, joinMs = 15_000L))
    }
}
