package com.nuvio.tv.core.cleanstream

/*
 * NuvioTv-Clean: AI scenes found ahead of playback (the owner's request, December 2026).
 * The film is read about a minute ahead of what is on screen, one picture every couple
 * of seconds, and a small image model (TinyCLIP, CleanStreamSceneModel) scores each
 * picture as safe, kissing, nudity or sex. These rules turn those scores into scenes:
 * nudity is blurred, kissing and sex scenes are skipped (children's profiles) or asked
 * about on the scene card (adults), as the profile chose in "What to skip".
 *
 * No Android code: tested by CleanStreamSceneRulesTest.
 */

/** What the model can tell apart. Order = the head's "classes" order. */
enum class AiSceneKind(val id: String) {
    KISSING("kissing"), NUDITY("nudity"), SEX("sex");

    companion object {
        fun of(id: String): AiSceneKind? = entries.firstOrNull { it.id == id }
    }
}

/** One picture the model looked at: where it is in the film and its score per kind (0..1). */
data class AiSceneFrame(val positionMs: Long, val scores: Map<AiSceneKind, Float>)

/** A scene found by the model, in this copy's own time. */
data class AiScene(
    val kind: AiSceneKind,
    val startMs: Long,
    val endMs: Long,
    val peak: Float,
    /** Pictures over the threshold (sent with the hint: the server shares only scenes of 2 or more). */
    val pictures: Int = 1,
) {
    val key: String get() = "ai-${kind.id}-$startMs-$endMs"
}

/** The small "head" that turns an embedding into scores: one row per prompt or class. */
data class AiSceneHead(
    val classes: List<String>,
    val scale: Float,
    /** Row weights, each [dim] long. */
    val rows: List<FloatArray>,
    /** Which class each row belongs to (index into [classes]). */
    val rowClass: IntArray,
    /** Optional bias per row (a trained head has one; the prompt head doesn't). */
    val rowBias: FloatArray,
)

object CleanStreamSceneRules {
    /** A picture is looked at every this many ms of film. */
    const val STEP_MS = 2_000L

    /** How far ahead of the screen the reading goes. */
    const val LOOK_AHEAD_MS = 60_000L

    /** Two pictures further apart than this (sparse key frames) get pictures in between. */
    const val MAX_GAP_MS = 5_000L

    /**
     * Score from which a picture counts for a kind. Kissing 0.5 -> 0.6 (December 2026): two
     * heads close together (talking, hugging) were blurred as kissing, and the owner's rule
     * is that a wrong blur on an innocent moment is worse than a missed kiss.
     */
    val THRESHOLDS: Map<AiSceneKind, Float> = mapOf(
        AiSceneKind.KISSING to 0.60f,
        AiSceneKind.NUDITY to 0.50f,
        AiSceneKind.SEX to 0.45f,
    )

    /** A scene seen on one picture only must be this sure (otherwise one odd picture would skip). */
    const val SINGLE_FRAME_SCORE = 0.75f

    /**
     * Nudity seen on one picture only must be surer still: a bare-chested fighter scored 0.91
     * on one picture and the fight was blurred (Troy 10:13, build 243). Real nudity shows on
     * several pictures, or comes with a sex score.
     */
    const val SINGLE_FRAME_NUDITY_SCORE = 0.95f

    /**
     * The score one picture alone needs for [kind] to count as a scene: never for kissing or
     * sex. Clayface (December 2026): clay and skin textures gave 35 one-picture "sex" scenes,
     * some at 0.9; a real sex scene lasts long enough for two pictures.
     */
    fun singleFrameScore(kind: AiSceneKind): Float = when (kind) {
        AiSceneKind.NUDITY -> SINGLE_FRAME_NUDITY_SCORE
        AiSceneKind.KISSING, AiSceneKind.SEX -> Float.MAX_VALUE
        else -> SINGLE_FRAME_SCORE
    }

    /** Pictures over the threshold a scene of [kind] needs (a kiss: three in one run). */
    fun minPictures(kind: AiSceneKind): Int = if (kind == AiSceneKind.KISSING) KISSING_MIN_PICTURES else 2

    const val KISSING_MIN_PICTURES = 3

    /** Body check: nudity stays only with a bare body part this sure (NudeNet). */
    const val BODY_NUDITY_PART = 0.40f

    /**
     * Body check: sex stays only with a bare body part this sure. A very sure sex score alone
     * (0.85) used to be enough, for scenes under the sheets; Clayface's clay scored 0.9, and a
     * wrong blur is worse than a missed scene (the owner's rule, December 2026).
     */
    const val BODY_SEX_PART = 0.25f

    /** True when [scores] flag nudity or sex, so NudeNet should look at the picture. */
    fun needsBodyCheck(scores: Map<AiSceneKind, Float>): Boolean =
        (scores[AiSceneKind.NUDITY] ?: 0f) >= THRESHOLDS.getValue(AiSceneKind.NUDITY) ||
            (scores[AiSceneKind.SEX] ?: 0f) >= THRESHOLDS.getValue(AiSceneKind.SEX)

    /**
     * Second opinion for nudity and sex (December 2026: bare chests, swimwear and dark
     * bedroom shots were blurred). [boxes] are NudeNet's findings on the same picture. A
     * nudity score over its threshold stays only with an exposed body part of at least
     * [BODY_NUDITY_PART]; a sex score with one of at least [BODY_SEX_PART]. Otherwise the score is lowered to just under its threshold,
     * so the picture counts as clean for that kind. Kissing is left as it is.
     */
    fun bodyCheck(scores: Map<AiSceneKind, Float>, boxes: List<AiBox>): Map<AiSceneKind, Float> {
        val bare = boxes.filter { it.label in CleanStreamAiHintRules.EXPOSED_LABELS }.maxOfOrNull { it.score } ?: 0f
        val out = scores.toMutableMap()
        val nudityLine = THRESHOLDS.getValue(AiSceneKind.NUDITY)
        val nudity = scores[AiSceneKind.NUDITY] ?: 0f
        if (nudity >= nudityLine && bare < BODY_NUDITY_PART) out[AiSceneKind.NUDITY] = nudityLine - 0.01f
        val sexLine = THRESHOLDS.getValue(AiSceneKind.SEX)
        val sex = scores[AiSceneKind.SEX] ?: 0f
        if (sex >= sexLine && bare < BODY_SEX_PART) out[AiSceneKind.SEX] = sexLine - 0.01f
        return out
    }

    /** Pictures of the same kind this close together make one scene. */
    const val JOIN_MS = 6_000L

    /**
     * Scores per class for one embedding: softmax over all rows of
     * scale * (row . embedding) + bias, then each class's rows added up.
     */
    fun score(head: AiSceneHead, embedding: FloatArray): Map<String, Float> {
        val n = head.rows.size
        if (n == 0) return emptyMap()
        val logits = FloatArray(n)
        for (r in 0 until n) {
            val w = head.rows[r]
            var dot = 0f
            val len = minOf(w.size, embedding.size)
            for (i in 0 until len) dot += w[i] * embedding[i]
            logits[r] = head.scale * dot + head.rowBias.getOrElse(r) { 0f }
        }
        val max = logits.max()
        var sum = 0.0
        val p = DoubleArray(n)
        for (r in 0 until n) {
            p[r] = Math.exp((logits[r] - max).toDouble())
            sum += p[r]
        }
        val out = LinkedHashMap<String, Float>()
        head.classes.forEach { out[it] = 0f }
        for (r in 0 until n) {
            val c = head.classes.getOrNull(head.rowClass[r]) ?: continue
            out[c] = (out[c] ?: 0f) + (p[r] / sum).toFloat()
        }
        return out
    }

    /** Class scores as kinds (the "safe" class is left out). */
    fun kindScores(scores: Map<String, Float>): Map<AiSceneKind, Float> =
        scores.mapNotNull { (k, v) -> AiSceneKind.of(k)?.let { it to v } }.toMap()

    /**
     * Scenes from the pictures looked at so far. For each kind, pictures over its threshold
     * that are at most [JOIN_MS] apart are one scene. A scene needs [minPictures] pictures
     * over the threshold, or one picture at [singleFrameScore] (never for kissing or sex). The true start lies between the last clean picture and the
     * first flagged one, so the scene starts just after that clean picture (or [STEP_MS]
     * before the first flagged one), and it ends at the next clean picture (or [STEP_MS]
     * after the last flagged one). The player adds the profile's safety margin on top.
     */
    fun scenes(frames: List<AiSceneFrame>): List<AiScene> {
        val sorted = frames.sortedBy { it.positionMs }
        val out = mutableListOf<AiScene>()
        for (kind in AiSceneKind.entries) {
            val threshold = THRESHOLDS.getValue(kind)
            var i = 0
            while (i < sorted.size) {
                if ((sorted[i].scores[kind] ?: 0f) < threshold) { i++; continue }
                // A run of flagged pictures, allowing clean ones in between up to JOIN_MS
                val first = i
                var last = i
                var peak = sorted[i].scores[kind] ?: 0f
                var count = 1
                var j = i + 1
                while (j < sorted.size && sorted[j].positionMs - sorted[last].positionMs <= JOIN_MS) {
                    val s = sorted[j].scores[kind] ?: 0f
                    if (s >= threshold) {
                        last = j
                        count++
                        if (s > peak) peak = s
                    }
                    j++
                }
                // Few key frames: a flagged picture of the same kind right next to this run, across
                // a gap of up to BRIDGE_MS with no picture in it, counts too (Troy's 4K copy gave
                // two sure pictures 10 s apart inside one scene); the scenes stay as they are
                fun bridged(k: Int, from: Int) = k in sorted.indices &&
                    kotlin.math.abs(sorted[k].positionMs - sorted[from].positionMs) <= BRIDGE_MS &&
                    (sorted[k].scores[kind] ?: 0f) >= threshold
                if (bridged(first - 1, first)) count++
                if (bridged(last + 1, last)) count++
                if (count >= minPictures(kind) || peak >= singleFrameScore(kind)) {
                    val firstMs = sorted[first].positionMs
                    val lastMs = sorted[last].positionMs
                    val before = sorted.getOrNull(first - 1)?.positionMs
                    val after = sorted.getOrNull(last + 1)?.positionMs
                    val start = if (before != null && firstMs - before <= MAX_GAP_MS) before + 1 else firstMs - STEP_MS
                    val end = if (after != null && after - lastMs <= MAX_GAP_MS) after else lastMs + STEP_MS
                    out += AiScene(kind, start.coerceAtLeast(0L), end, peak, count)
                }
                i = last + 1
            }
        }
        return out.sortedBy { it.startMs }
    }

    /**
     * Pictures to read exactly between two key frames [fromMs] and [toMs]. Reading normally
     * takes the next key frame (cheap: one picture to decode). When key frames are further
     * apart than [MAX_GAP_MS], the pictures in between are read exactly every [STEP_MS], as
     * long as reading keeps up ([avgReadMs] under a third of [STEP_MS]), so short scenes in
     * films with few key frames are still seen.
     */
    fun gapFill(fromMs: Long, toMs: Long, avgReadMs: Long): List<Long> {
        if (toMs - fromMs <= MAX_GAP_MS || avgReadMs >= STEP_MS / 3) return emptyList()
        val out = mutableListOf<Long>()
        var t = fromMs + STEP_MS
        while (t < toMs - STEP_MS / 2) {
            out += t
            t += STEP_MS
        }
        return out
    }

    /**
     * Where reading continues after a picture: playback moved away (a seek back, or far
     * ahead of what was read) restarts it from [positionMs]; otherwise it goes on from
     * [cursorMs].
     */
    fun resumeFrom(cursorMs: Long, positionMs: Long): Long =
        if (cursorMs < positionMs - STEP_MS || cursorMs > positionMs + LOOK_AHEAD_MS + 30_000L) positionMs else cursorMs

    /** True when reading is far enough ahead and can wait. */
    fun aheadEnough(cursorMs: Long, positionMs: Long): Boolean = cursorMs > positionMs + LOOK_AHEAD_MS

    /**
     * The parts of [scenes] (of [kinds]) to blur, following the shots: a scene is blurred
     * from its first flagged picture and the blur lifts once two pictures IN A ROW are clean
     * (a cutaway to someone talking), until the next flagged picture. One clean-looking
     * picture between flagged ones keeps the blur (it had flickered, Troy 13:17), and a whole
     * scene was blurred through its cutaways (Troy 5:40, December 2026).
     * A part starts just after the clean picture before it (or [STEP_MS] before its first
     * flagged picture) and ends at the first of the two clean pictures. With [openEnded]
     * (from the screen: the newest picture is now), a part with no two clean pictures after
     * it yet lasts until [tailMs] after the newest picture; otherwise [tailMs] after its last
     * flagged picture, or at a single clean picture that ends the scene.
     * [minCleanMs]: the two clean pictures must be at least this far apart, so faster
     * pictures (from the screen near a scene) don't make the blur lift sooner.
     */
    fun blurSpans(
        frames: List<AiSceneFrame>,
        scenes: List<AiScene>,
        kinds: Set<AiSceneKind>,
        openEnded: Boolean = false,
        tailMs: Long = STEP_MS,
        minCleanMs: Long = 0L,
        /**
         * Reading ahead (disk cache): blurred parts at most this far apart become one even with
         * clean pictures between them, and the newest part stays until the pictures reach this
         * far past its end (a following part may still join it). Close-ups of faces inside a sex
         * scene scored clean and the blur lifted at Troy 7:12 for 12 s (build 245). 0 = off.
         */
        joinMs: Long = 0L,
    ): List<Pair<Long, Long>> {
        val sorted = frames.sortedBy { it.positionMs }
        fun flagged(f: AiSceneFrame) = kinds.any { k -> (f.scores[k] ?: 0f) >= THRESHOLDS.getValue(k) }
        val out = mutableListOf<Pair<Long, Long>>()
        for (scene in scenes) {
            if (scene.kind !in kinds) continue
            val first = sorted.indexOfFirst { it.positionMs >= scene.startMs }.takeIf { it >= 0 } ?: continue
            var spanStart: Long? = null
            var lastFlagMs = 0L
            var firstCleanMs = 0L
            var cleanRun = 0
            var i = first
            while (i < sorted.size && sorted[i].positionMs <= scene.endMs) {
                val f = sorted[i]
                if (flagged(f)) {
                    if (spanStart == null) {
                        val prev = sorted.getOrNull(i - 1)?.positionMs
                        spanStart = if (prev != null && f.positionMs - prev <= MAX_GAP_MS) prev + 1 else f.positionMs - STEP_MS
                    }
                    lastFlagMs = f.positionMs
                    cleanRun = 0
                } else if (spanStart != null) {
                    cleanRun++
                    if (cleanRun == 1) firstCleanMs = f.positionMs
                    // Two clean pictures in a row, at least [minCleanMs] apart (pictures can come quickly)
                    if (cleanRun >= 2 && f.positionMs - firstCleanMs >= minCleanMs) {
                        out += spanStart.coerceAtLeast(0L) to firstCleanMs
                        spanStart = null
                        cleanRun = 0
                    }
                }
                i++
            }
            val open = spanStart ?: continue
            val end = when {
                // Only while this part reaches the newest picture (an older scene has ended)
                openEnded && i >= sorted.size -> sorted.last().positionMs + tailMs
                cleanRun >= 1 -> firstCleanMs
                else -> lastFlagMs + tailMs
            }
            out += open.coerceAtLeast(0L) to end
        }
        // Bridge a gap with no picture at all between two blurred parts (sparse key frames: the
        // blur lifted for 4 s in the middle of a scene, Troy 6:59, build 238); a clean picture
        // in between keeps the gap (a real cutaway)
        val merged = mutableListOf<Pair<Long, Long>>()
        for (span in out.sortedBy { it.first }) {
            val last = merged.lastOrNull()
            val gapClean = last != null && sorted.any { f ->
                !flagged(f) && f.positionMs >= last.second - tailMs && f.positionMs < span.first
            }
            val joins = last != null && (
                (span.first <= last.second + BRIDGE_MS && !gapClean) || span.first - last.second <= joinMs
            )
            if (last != null && joins) {
                merged[merged.size - 1] = last.first to maxOf(last.second, span.second)
            } else {
                merged += span
            }
        }
        // The newest part: until the pictures reach [joinMs] past its end, a part after it may
        // still join, so it stays (no further than the newest picture, or [joinMs] past its end)
        val newest = sorted.lastOrNull()?.positionMs
        if (joinMs > 0 && newest != null && merged.isNotEmpty()) {
            val last = merged.last()
            if (newest < last.second + joinMs) {
                merged[merged.size - 1] = last.first to maxOf(last.second, minOf(newest + STEP_MS, last.second + joinMs))
            }
        }
        return merged
    }

    /** Reading ahead: blurred parts at most this far apart become one, clean pictures or not. */
    const val JOIN_AHEAD_MS = 15_000L

    /** Blurred parts at most this far apart, with no picture between them, become one. */
    const val BRIDGE_MS = 12_000L

    /** True while [positionMs] is inside a nudity scene (with [marginMs] each side): blur. */
    fun blurAt(positionMs: Long, scenes: List<AiScene>, marginMs: Long): Boolean =
        scenes.any { it.kind == AiSceneKind.NUDITY && positionMs >= it.startMs - marginMs && positionMs < it.endMs + marginMs }

    /**
     * The kissing and sex scenes as skips for the player, leaving out kinds the profile
     * allows and scenes already in the skip data ([known], on-screen start/end, 2 s slack).
     * Times are given as the player expects them for skip data, without this TV's timing
     * adjustment ([offsetMs]), because the player adds it back.
     */
    fun asSkips(
        scenes: List<AiScene>,
        allowed: Set<AiSceneKind>,
        known: List<Pair<Long, Long>>,
        offsetMs: Long,
    ): List<CleanSkip> = scenes
        .filter { it.kind != AiSceneKind.NUDITY && it.kind !in allowed }
        .filterNot { s -> known.any { (a, b) -> a - 2_000 <= s.endMs && s.startMs <= b + 2_000 } }
        .map { s ->
            CleanSkip(
                startMs = s.startMs - offsetMs,
                endMs = s.endMs - offsetMs,
                channel = "both",
                label = if (s.kind == AiSceneKind.KISSING) "Kissing (AI)" else "Sexual scene (AI)",
                category = "sex",
                severity = if (s.kind == AiSceneKind.KISSING) "low" else "high",
                forChildren = true,
                ai = true,
            )
        }
}
