package com.nuvio.tv.core.cleanstream

/*
 * NuvioTv-Clean: turns what NudeNet saw in the picture (checked every 3 s while an
 * editor watches) into possible scenes for editors to check. Nothing is skipped
 * because of these hints. No Android code: tested by CleanStreamAiHintRulesTest.
 * Rules agreed in docs/superpowers/specs/2026-12-02-ai-scene-hints-design.md.
 */

/** One thing NudeNet found: its label, score and box (fractions of the frame, 0..1). */
data class AiBox(val label: String, val score: Float, val x: Float, val y: Float, val w: Float, val h: Float)

/** What was found in the frame shown at [positionMs]. */
data class AiFrame(val positionMs: Long, val boxes: List<AiBox>)

enum class AiFrameKind { NUDITY, SEX, KISSING, NONE }

object CleanStreamAiHintRules {
    /** How often a frame is checked; also added to a hint's last frame. */
    const val FRAME_STEP_MS = 3_000L
    private const val MIN_SCORE = 0.5f
    /** Exposed parts count from 0.40 (the owner's choice, December 2026: Troy's scene reached only 0.44). */
    private const val NUDITY_SCORE = 0.4f
    /**
     * One frame this sure is enough on its own (a short scene may give only one). The owner
     * lowered it from 0.60 to 0.50 (December 2026): Troy's 6:19 scene gave one frame at 0.57.
     */
    private const val STRONG_NUDITY_SCORE = 0.5f
    // Kissing: two big, sure faces that touch or overlap at the same height. Build 214 showed
    // many wrong "possible kissing" cards: two people side by side in a conversation passed the
    // old rule (faces 6 % of the width, up to 2 % apart), so it was tightened (December 2026).
    private const val FACE_SCORE = 0.6f
    private const val MIN_FACE_WIDTH = 0.10f
    private const val MAX_FACE_GAP = 0.0f
    private const val MAX_FACE_HEIGHT_DIFF = 0.10f
    /** Frames further apart than this are never part of the same hint (a seek, a skip). */
    private const val MAX_GAP_MS = 9_000L

    val EXPOSED_LABELS: Set<String> get() = EXPOSED
    private val EXPOSED = setOf(
        "FEMALE_BREAST_EXPOSED", "FEMALE_GENITALIA_EXPOSED", "MALE_GENITALIA_EXPOSED",
        "BUTTOCKS_EXPOSED", "ANUS_EXPOSED",
    )
    private val FACES = setOf("FACE_FEMALE", "FACE_MALE")

    /** What one frame looks like. */
    fun classify(frame: AiFrame): AiFrameKind {
        val nudity = frame.boxes.any { it.label in EXPOSED && it.score >= NUDITY_SCORE }
        val faces = frame.boxes.filter { it.label in FACES && it.score >= MIN_SCORE }
        if (nudity) return if (faces.size >= 2) AiFrameKind.SEX else AiFrameKind.NUDITY
        val big = faces.filter { it.w >= MIN_FACE_WIDTH && it.score >= FACE_SCORE }
        for (i in big.indices) for (j in i + 1 until big.size) {
            if (close(big[i], big[j])) return AiFrameKind.KISSING
        }
        return AiFrameKind.NONE
    }

    /** True when one frame alone is enough: an exposed part at 0.50 or more. */
    fun strong(frame: AiFrame): Boolean = frame.boxes.any { it.label in EXPOSED && it.score >= STRONG_NUDITY_SCORE }

    private fun close(a: AiBox, b: AiBox): Boolean {
        val gap = maxOf(b.x - (a.x + a.w), a.x - (b.x + b.w)) // negative when they overlap
        val heightDiff = kotlin.math.abs((a.y + a.h / 2) - (b.y + b.h / 2))
        return gap <= MAX_FACE_GAP && heightDiff <= MAX_FACE_HEIGHT_DIFF
    }

    /** Why [frame] counted, for the sync report: the surest exposed part, or the two faces. */
    fun reason(frame: AiFrame): String {
        val part = frame.boxes.filter { it.label in EXPOSED }.maxByOrNull { it.score }
        if (part != null && part.score >= NUDITY_SCORE) return "%s %.2f".format(java.util.Locale.US, part.label.lowercase(), part.score)
        val faces = frame.boxes.filter { it.label in FACES }.sortedByDescending { it.w }.take(2)
        return faces.joinToString(" + ") { "face %.2f w%.2f".format(java.util.Locale.US, it.score, it.w) }.ifEmpty { "nothing" }
    }

    /**
     * Hints from the checked frames: a frame counts when 2 of 3 frames in a row around
     * it are of its kind (kissing: all 3); counting frames close together (at most 9 s apart) make one
     * hint, from the first to the last counting frame plus one step.
     */
    fun hints(frames: List<AiFrame>): List<CleanStreamSoundNotes.Hint> {
        val sorted = frames.sortedBy { it.positionMs }
        val kinds = sorted.map { classify(it) }
        val result = mutableListOf<CleanStreamSoundNotes.Hint>()
        for ((kind, name) in listOf(AiFrameKind.NUDITY to "nudity", AiFrameKind.SEX to "sex", AiFrameKind.KISSING to "kissing")) {
            val counting = sorted.indices.filter { i ->
                kinds[i] == kind && (kind != AiFrameKind.KISSING && strong(sorted[i]) || (maxOf(0, i - 2)..i).any { start ->
                    val window = (start..minOf(sorted.lastIndex, start + 2))
                    i in window && window.count { kinds[it] == kind } >= (if (kind == AiFrameKind.KISSING) 3 else 2)
                })
            }
            var groupStart: Long? = null
            var last = 0L
            for (i in counting) {
                val at = sorted[i].positionMs
                if (groupStart != null && at - last > MAX_GAP_MS) {
                    result += CleanStreamSoundNotes.Hint(groupStart, last + FRAME_STEP_MS, name, listOf("AI"))
                    groupStart = null
                }
                if (groupStart == null) groupStart = at
                last = at
            }
            if (groupStart != null) result += CleanStreamSoundNotes.Hint(groupStart, last + FRAME_STEP_MS, name, listOf("AI"))
        }
        return result.sortedBy { it.startMs }
    }
}
