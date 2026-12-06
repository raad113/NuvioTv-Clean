package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanStreamAiHintRulesTest {
    private fun box(label: String, score: Float = 0.7f, x: Float = 0.4f, w: Float = 0.1f, y: Float = 0.3f, h: Float = 0.15f) =
        AiBox(label, score, x, y, w, h)
    private fun frame(s: Int, vararg boxes: AiBox) = AiFrame(s * 1000L, boxes.toList())
    private val breast = box("FEMALE_BREAST_EXPOSED")

    @Test fun exposedBreastIsNudity() = assertEquals(AiFrameKind.NUDITY, CleanStreamAiHintRules.classify(frame(0, breast)))

    @Test fun lowScoreIsNothing() =
        assertEquals(AiFrameKind.NONE, CleanStreamAiHintRules.classify(frame(0, box("FEMALE_BREAST_EXPOSED", score = 0.3f))))

    @Test fun nudityWithTwoFacesIsSex() = assertEquals(
        AiFrameKind.SEX,
        CleanStreamAiHintRules.classify(frame(0, breast, box("FACE_FEMALE", x = 0.1f), box("FACE_MALE", x = 0.7f))),
    )

    @Test fun twoCloseFacesAreKissing() = assertEquals(
        AiFrameKind.KISSING,
        CleanStreamAiHintRules.classify(frame(0, box("FACE_FEMALE", x = 0.40f), box("FACE_MALE", x = 0.49f))),
    )

    @Test fun twoFarFacesAreNothing() = assertEquals(
        AiFrameKind.NONE,
        CleanStreamAiHintRules.classify(frame(0, box("FACE_FEMALE", x = 0.1f), box("FACE_MALE", x = 0.7f))),
    )

    @Test fun smallFacesAreNotKissing() = assertEquals(
        AiFrameKind.NONE,
        CleanStreamAiHintRules.classify(frame(0, box("FACE_FEMALE", x = 0.40f, w = 0.03f), box("FACE_MALE", x = 0.43f, w = 0.03f))),
    )

    // Build 214: two people side by side in a conversation were taken for kissing
    @Test fun sideBySideFacesAreNotKissing() {
        assertEquals(AiFrameKind.NONE, CleanStreamAiHintRules.classify(frame(0, box("FACE_FEMALE", x = 0.40f), box("FACE_MALE", x = 0.51f))))
        assertEquals(AiFrameKind.NONE, CleanStreamAiHintRules.classify(frame(0, box("FACE_FEMALE", x = 0.40f, w = 0.08f), box("FACE_MALE", x = 0.47f, w = 0.08f))))
        assertEquals(AiFrameKind.NONE, CleanStreamAiHintRules.classify(frame(0, box("FACE_FEMALE", x = 0.40f, score = 0.55f), box("FACE_MALE", x = 0.49f))))
    }

    @Test fun kissingNeedsThreeInARow() {
        val kiss = arrayOf(box("FACE_FEMALE", x = 0.40f), box("FACE_MALE", x = 0.49f))
        assertTrue(CleanStreamAiHintRules.hints(listOf(frame(0, *kiss), frame(3), frame(6, *kiss))).isEmpty())
        val hints = CleanStreamAiHintRules.hints(listOf(frame(0, *kiss), frame(3, *kiss), frame(6, *kiss)))
        assertEquals(listOf("kissing"), hints.map { it.kind })
        assertEquals("female_breast_exposed 0.70", CleanStreamAiHintRules.reason(frame(0, breast)))
    }

    @Test fun hintsNeedTwoOfThree() {
        val two = CleanStreamAiHintRules.hints(listOf(frame(0, breast), frame(3), frame(6, breast)))
        assertEquals(1, two.size)
        assertEquals("nudity", two[0].kind)
        assertEquals(0L, two[0].startMs)
        assertEquals(9_000L, two[0].endMs) // last qualifying frame + 3 s
        val weak = box("FEMALE_BREAST_EXPOSED", score = 0.45f)
        assertTrue(CleanStreamAiHintRules.hints(listOf(frame(0, weak), frame(3), frame(6))).isEmpty())
    }

    // The owner's choice (December 2026): exposed parts count from 0.40, and one frame at
    // 0.60 or more is enough on its own
    @Test fun scoreFromPointFourCounts() {
        val troy = box("FEMALE_GENITALIA_EXPOSED", score = 0.44f)
        assertEquals(AiFrameKind.NUDITY, CleanStreamAiHintRules.classify(frame(0, troy)))
        assertEquals(1, CleanStreamAiHintRules.hints(listOf(frame(0, troy), frame(1, troy))).size)
        assertTrue(CleanStreamAiHintRules.hints(listOf(frame(0, troy), frame(3), frame(6))).isEmpty())
    }

    @Test fun troysSingleFrameCounts() {
        val troy = box("FEMALE_GENITALIA_EXPOSED", score = 0.57f)
        assertEquals(1, CleanStreamAiHintRules.hints(listOf(frame(0), frame(3, troy), frame(6))).size)
    }

    @Test fun oneStrongFrameIsEnough() {
        val hints = CleanStreamAiHintRules.hints(listOf(frame(0), frame(3, breast), frame(6)))
        assertEquals(1, hints.size)
        assertEquals(3_000L, hints[0].startMs)
        assertTrue(CleanStreamAiHintRules.strong(frame(0, breast)))
    }

    @Test fun gapSplitsHints() {
        val hints = CleanStreamAiHintRules.hints(listOf(frame(0, breast), frame(3, breast), frame(20, breast), frame(23, breast)))
        assertEquals(2, hints.size)
    }

    @Test fun unsortedFramesAreSorted() {
        val hints = CleanStreamAiHintRules.hints(listOf(frame(3, breast), frame(0, breast)))
        assertEquals(1, hints.size)
        assertEquals(0L, hints[0].startMs)
    }

    @Test fun hintsAreMarkedAi() {
        val hints = CleanStreamAiHintRules.hints(listOf(frame(0, breast), frame(3, breast)))
        assertEquals(listOf("AI"), hints[0].notes)
    }
}
