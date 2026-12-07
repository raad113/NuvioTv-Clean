package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanStreamSceneRulesTest {
    private fun f(s: Int, kiss: Float = 0f, nude: Float = 0f, sex: Float = 0f) = AiSceneFrame(
        s * 1000L,
        mapOf(AiSceneKind.KISSING to kiss, AiSceneKind.NUDITY to nude, AiSceneKind.SEX to sex),
    )

    @Test fun cleanFilmHasNoScenes() =
        assertTrue(CleanStreamSceneRules.scenes((0..60 step 2).map { f(it) }).isEmpty())

    @Test fun twoKissingPicturesMakeOneScene() {
        val scenes = CleanStreamSceneRules.scenes(listOf(f(10), f(12, kiss = 0.8f), f(14, kiss = 0.6f), f(16)))
        assertEquals(1, scenes.size)
        val s = scenes[0]
        assertEquals(AiSceneKind.KISSING, s.kind)
        // Starts just after the last clean picture, ends at the next clean one
        assertEquals(10_001L, s.startMs)
        assertEquals(16_000L, s.endMs)
        assertEquals(0.8f, s.peak, 0.001f)
    }

    @Test fun oneWeakPictureIsIgnored() =
        assertTrue(CleanStreamSceneRules.scenes(listOf(f(10), f(12, kiss = 0.6f), f(14))).isEmpty())

    @Test fun oneSurePictureIsAScene() =
        assertEquals(1, CleanStreamSceneRules.scenes(listOf(f(10), f(12, nude = 0.97f), f(14))).size)

    @Test fun shortCleanBreakKeepsOneScene() {
        // A clean picture in the middle (a cut to a face) does not split the scene
        val scenes = CleanStreamSceneRules.scenes(listOf(f(10), f(12, sex = 0.7f), f(14), f(16, sex = 0.7f), f(18)))
        assertEquals(1, scenes.size)
        assertEquals(10_001L, scenes[0].startMs)
        assertEquals(18_000L, scenes[0].endMs)
    }

    @Test fun longCleanBreakMakesTwoScenes() {
        val frames = listOf(f(10), f(12, kiss = 0.9f), f(14), f(16), f(18), f(20), f(22, kiss = 0.9f), f(24))
        assertEquals(2, CleanStreamSceneRules.scenes(frames).size)
    }

    @Test fun firstPictureStartsOneStepEarlier() {
        val s = CleanStreamSceneRules.scenes(listOf(f(30, nude = 0.97f), f(32))).single()
        assertEquals(28_000L, s.startMs)
    }

    @Test fun oneNudityPictureNeedsToBeVerySure() {
        // A bare-chested fighter scored 0.91 on one picture (Troy 10:13)
        assertEquals(0, CleanStreamSceneRules.scenes(listOf(f(10), f(12, nude = 0.91f), f(14))).size)
        // Two pictures over the line still make a scene
        assertEquals(1, CleanStreamSceneRules.scenes(listOf(f(10), f(12, nude = 0.6f), f(14, nude = 0.6f), f(16))).size)
        // One sure sex picture is still enough
        assertEquals(1, CleanStreamSceneRules.scenes(listOf(f(10), f(12, sex = 0.91f), f(14))).size)
    }

    @Test fun kindsAreSeparate() {
        val scenes = CleanStreamSceneRules.scenes(listOf(f(10), f(12, kiss = 0.9f, nude = 0.97f), f(14)))
        assertEquals(setOf(AiSceneKind.KISSING, AiSceneKind.NUDITY), scenes.map { it.kind }.toSet())
    }

    @Test fun scoresAddUpPerClass() {
        val head = AiSceneHead(
            classes = listOf("safe", "kissing", "nudity", "sex"),
            scale = 100f,
            rows = listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f), floatArrayOf(0f, 1f)),
            rowClass = intArrayOf(0, 1, 1),
            rowBias = floatArrayOf(0f, 0f, 0f),
        )
        val s = CleanStreamSceneRules.score(head, floatArrayOf(0f, 1f))
        assertEquals(1f, s.getValue("kissing"), 0.001f)
        assertEquals(0f, s.getValue("safe"), 0.001f)
        assertEquals(0f, s.getValue("sex"), 0.001f)
        assertEquals(1f, s.values.sum(), 0.001f)
    }

    @Test fun blurOnlyForNudity() {
        val scenes = listOf(AiScene(AiSceneKind.NUDITY, 10_000, 20_000, 0.9f), AiScene(AiSceneKind.KISSING, 30_000, 40_000, 0.9f))
        assertTrue(CleanStreamSceneRules.blurAt(9_500, scenes, marginMs = 1_000))
        assertTrue(CleanStreamSceneRules.blurAt(15_000, scenes, marginMs = 1_000))
        assertFalse(CleanStreamSceneRules.blurAt(21_500, scenes, marginMs = 1_000))
        assertFalse(CleanStreamSceneRules.blurAt(35_000, scenes, marginMs = 1_000))
    }

    @Test fun skipsLeaveOutNudityAllowedKindsAndKnownScenes() {
        val scenes = listOf(
            AiScene(AiSceneKind.NUDITY, 10_000, 20_000, 0.9f),
            AiScene(AiSceneKind.KISSING, 30_000, 40_000, 0.9f),
            AiScene(AiSceneKind.SEX, 60_000, 70_000, 0.9f),
            AiScene(AiSceneKind.SEX, 100_000, 110_000, 0.9f),
        )
        val skips = CleanStreamSceneRules.asSkips(
            scenes,
            allowed = setOf(AiSceneKind.KISSING),
            known = listOf(99_000L to 105_000L),
            offsetMs = 500,
        )
        val s = skips.single()
        // Given without this TV's adjustment: the player adds it back
        assertEquals(59_500L, s.startMs)
        assertEquals(69_500L, s.endMs)
        assertEquals("sex", s.category)
        assertEquals("high", s.severity)
        assertTrue(s.ai)
        assertEquals(CleanStreamFilterChoices.Kind.SEX, CleanStreamFilterChoices.kindOf(s.category, s.severity))
    }

    @Test fun kissingSkipIsKissingKind() {
        val s = CleanStreamSceneRules.asSkips(listOf(AiScene(AiSceneKind.KISSING, 0, 5_000, 0.9f)), emptySet(), emptyList(), 0).single()
        assertEquals(CleanStreamFilterChoices.Kind.KISSING, CleanStreamFilterChoices.kindOf(s.category, s.severity))
    }

    @Test fun readingRestartsAfterASeek() {
        assertEquals(100_000L, CleanStreamSceneRules.resumeFrom(cursorMs = 50_000, positionMs = 100_000))
        assertEquals(500_000L, CleanStreamSceneRules.resumeFrom(cursorMs = 160_000, positionMs = 500_000))
        assertEquals(130_000L, CleanStreamSceneRules.resumeFrom(cursorMs = 130_000, positionMs = 100_000))
    }

    @Test fun gapsAreFilledOnlyWhenLongAndReadingKeepsUp() {
        assertEquals(listOf(12_000L, 14_000L, 16_000L), CleanStreamSceneRules.gapFill(10_000, 18_000, avgReadMs = 300))
        assertTrue(CleanStreamSceneRules.gapFill(10_000, 14_000, avgReadMs = 300).isEmpty())
        assertTrue(CleanStreamSceneRules.gapFill(10_000, 18_000, avgReadMs = 900).isEmpty())
    }
}
