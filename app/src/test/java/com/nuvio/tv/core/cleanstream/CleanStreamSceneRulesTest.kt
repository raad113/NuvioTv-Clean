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

    @Test fun threeKissingPicturesMakeOneScene() {
        val scenes = CleanStreamSceneRules.scenes(listOf(f(10), f(12, kiss = 0.8f), f(14, kiss = 0.6f), f(16, kiss = 0.7f), f(18)))
        assertEquals(1, scenes.size)
        val s = scenes[0]
        assertEquals(AiSceneKind.KISSING, s.kind)
        // Starts just after the last clean picture, ends at the next clean one
        assertEquals(10_001L, s.startMs)
        assertEquals(18_000L, s.endMs)
        assertEquals(0.8f, s.peak, 0.001f)
    }

    // Two heads close together scored as kissing on a picture or two (December 2026): a kiss
    // needs three sure pictures, and one picture is never enough
    @Test fun twoKissingPicturesAreNotAScene() =
        assertTrue(CleanStreamSceneRules.scenes(listOf(f(10), f(12, kiss = 0.7f), f(14, kiss = 0.7f), f(16))).isEmpty())

    @Test fun oneVerySureKissingPictureIsNotAScene() =
        assertTrue(CleanStreamSceneRules.scenes(listOf(f(10), f(12, kiss = 0.99f), f(14))).isEmpty())

    @Test fun kissingUnderTheNewThresholdIsIgnored() =
        assertTrue(CleanStreamSceneRules.scenes(listOf(f(10), f(12, kiss = 0.55f), f(14, kiss = 0.55f), f(16, kiss = 0.55f), f(18))).isEmpty())

    // Clayface (December 2026): clay and skin textures gave 35 one-picture "sex" scenes. One
    // picture is never enough for sex, however sure
    @Test fun oneSexPictureIsNeverAScene() {
        assertTrue(CleanStreamSceneRules.scenes(listOf(f(10), f(12, sex = 0.8f), f(14))).isEmpty())
        assertTrue(CleanStreamSceneRules.scenes(listOf(f(10), f(12, sex = 0.99f), f(14))).isEmpty())
        val two = CleanStreamSceneRules.scenes(listOf(f(10), f(12, sex = 0.6f), f(14, sex = 0.5f), f(16))).single()
        assertEquals(AiSceneKind.SEX, two.kind)
        assertEquals(2, two.pictures)
    }

    private fun box(label: String, score: Float) = AiBox(label, score, 0f, 0f, 0.1f, 0.1f)

    @Test fun bodyCheckLowersNudityWithoutBareParts() {
        val out = CleanStreamSceneRules.bodyCheck(
            mapOf(AiSceneKind.NUDITY to 0.9f, AiSceneKind.SEX to 0.6f, AiSceneKind.KISSING to 0.3f),
            listOf(box("FACE_FEMALE", 0.9f), box("MALE_BREAST_EXPOSED", 0.8f), box("FEMALE_BREAST_EXPOSED", 0.3f)),
        )
        assertTrue(out.getValue(AiSceneKind.NUDITY) < CleanStreamSceneRules.THRESHOLDS.getValue(AiSceneKind.NUDITY))
        // 0.3 is enough for sex (0.25), not for nudity (0.4)
        assertEquals(0.6f, out.getValue(AiSceneKind.SEX), 0.001f)
        assertEquals(0.3f, out.getValue(AiSceneKind.KISSING), 0.001f)
    }

    @Test fun bodyCheckKeepsNudityWithABarePart() {
        val out = CleanStreamSceneRules.bodyCheck(mapOf(AiSceneKind.NUDITY to 0.9f), listOf(box("BUTTOCKS_EXPOSED", 0.5f)))
        assertEquals(0.9f, out.getValue(AiSceneKind.NUDITY), 0.001f)
    }

    // A very sure sex score no longer skips the body check (Clayface: clay scored 0.9 as sex)
    @Test fun bodyCheckClearsSureSexWithoutBareParts() {
        val out = CleanStreamSceneRules.bodyCheck(mapOf(AiSceneKind.SEX to 0.95f, AiSceneKind.NUDITY to 0.2f), emptyList())
        assertTrue(out.getValue(AiSceneKind.SEX) < CleanStreamSceneRules.THRESHOLDS.getValue(AiSceneKind.SEX))
        assertEquals(0.2f, out.getValue(AiSceneKind.NUDITY), 0.001f)
        val bare = CleanStreamSceneRules.bodyCheck(mapOf(AiSceneKind.SEX to 0.95f), listOf(box("FEMALE_BREAST_EXPOSED", 0.3f)))
        assertEquals(0.95f, bare.getValue(AiSceneKind.SEX), 0.001f)
    }

    @Test fun bodyCheckLowersUnsureSexWithoutBareParts() {
        val out = CleanStreamSceneRules.bodyCheck(mapOf(AiSceneKind.SEX to 0.7f), emptyList())
        assertTrue(out.getValue(AiSceneKind.SEX) < CleanStreamSceneRules.THRESHOLDS.getValue(AiSceneKind.SEX))
        assertTrue(CleanStreamSceneRules.needsBodyCheck(mapOf(AiSceneKind.SEX to 0.7f)))
        assertFalse(CleanStreamSceneRules.needsBodyCheck(mapOf(AiSceneKind.KISSING to 0.9f, AiSceneKind.SEX to 0.2f)))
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
        val frames = listOf(f(10), f(12, sex = 0.9f), f(14, sex = 0.9f), f(16), f(18), f(20), f(22), f(24, sex = 0.9f), f(26, sex = 0.9f), f(28))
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
        // One sex picture is never enough (Clayface)
        assertEquals(0, CleanStreamSceneRules.scenes(listOf(f(10), f(12, sex = 0.91f), f(14))).size)
    }

    @Test fun kindsAreSeparate() {
        val scenes = CleanStreamSceneRules.scenes(listOf(f(10), f(12, sex = 0.9f, nude = 0.97f), f(14, sex = 0.9f), f(16)))
        assertEquals(setOf(AiSceneKind.SEX, AiSceneKind.NUDITY), scenes.map { it.kind }.toSet())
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

    // Few key frames: two sure pictures 10 s apart with nothing between count for each other
    // (the blur joins them); with a clean picture between them, two single pictures (no scene)
    @Test fun sparsePicturesWithNothingBetweenCountTogether() {
        val sparse = CleanStreamSceneRules.scenes(listOf(f(0), f(10, sex = 0.9f), f(20, sex = 0.9f), f(22)))
        assertEquals(listOf(2, 2), sparse.map { it.pictures })
        assertTrue(CleanStreamSceneRules.scenes(listOf(f(0), f(10, sex = 0.9f), f(15), f(20, sex = 0.9f), f(22))).isEmpty())
    }
}
