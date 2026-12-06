package com.nuvio.tv.core.cleanstream

/*
 * NuvioTv-Clean: teaching the AI scene filter (the owner's plan, December 2026).
 *
 * On an editor's TV (the owner's choice: editors only), while the AI scene filter runs,
 * each picture's embedding (512 numbers from CleanStreamSceneModel, never the picture)
 * is kept for a while. When the editor answers about a moment, a few of those pictures
 * are sent to the skip server with the answer (POST /api/teach):
 *  - a scene of a kind: marked with OK, "✓ Right" on the scene card, or a confirmed
 *    scene from the skip data that this TV played;
 *  - "safe": "Not a scene" on a card, and now and then a clean moment far from any scene.
 * The server trains a better head each night (stremio-cleanstream, sceneTeaching.js) and
 * the TVs download it when it tests better (CleanStreamSceneModel.refreshHead).
 *
 * No Android code: tested by CleanStreamSceneTeachingTest.
 */

/** One part (tile) of a picture as sent: value = q[i] / 127 * scale. */
class TeachTile(val scale: Float, val q: ByteArray)

/** A picture the filter scored: on-screen time, its parts' embeddings and its scores. */
class TeachFrame(val positionMs: Long, val tiles: List<TeachTile>, val scores: Map<AiSceneKind, Float>)

/** An answer to send: what the moment was ("safe" or a kind), why, and when (on-screen times). */
data class TeachBag(
    val label: String,
    val source: String,
    val startMs: Long,
    val endMs: Long,
    val frames: List<TeachFrame>,
)

object CleanStreamSceneTeaching {
    const val SAFE = "safe"
    const val MAX_FRAMES = 12

    /** Pictures kept on the TV (about 30 minutes of film at one picture every 2 s; ~2 MB). */
    const val KEEP_FRAMES = 900

    /** A clean moment is sent at most this often. */
    const val BACKGROUND_EVERY_MS = 3 * 60_000L

    /** ...and only this far from any known or AI scene. */
    const val BACKGROUND_DISTANCE_MS = 90_000L

    /** Embedding as one byte per number plus a scale (what the server's decodeVec reads). */
    fun quantize(v: FloatArray): TeachTile {
        var max = 0f
        for (x in v) max = maxOf(max, kotlin.math.abs(x))
        val s = if (max > 0f) max else 1f
        val q = ByteArray(v.size) { i -> Math.round(v[i] / s * 127f).coerceIn(-127, 127).toByte() }
        return TeachTile(s, q)
    }

    /** The kind a skip-data scene is about, or null when the filter doesn't learn it. */
    fun labelFor(category: String, severity: String): String? = when (category) {
        "nudity" -> AiSceneKind.NUDITY.id
        "sex" -> if (severity == "low") AiSceneKind.KISSING.id else AiSceneKind.SEX.id
        else -> null
    }

    /**
     * Up to [MAX_FRAMES] pictures of [startMs]..[endMs], spread over it. A second is left
     * out at each end when the moment is long enough (its times can be a little off).
     */
    fun pick(frames: List<TeachFrame>, startMs: Long, endMs: Long): List<TeachFrame> {
        val trim = if (endMs - startMs > 4_000L) 1_000L else 0L
        val inside = frames.filter { it.positionMs >= startMs + trim && it.positionMs <= endMs - trim }
            .sortedBy { it.positionMs }
        if (inside.size <= MAX_FRAMES) return inside
        val step = inside.size.toDouble() / MAX_FRAMES
        return List(MAX_FRAMES) { inside[(it * step).toInt()] }
    }

    /** True when the pictures cover [startMs]..[endMs] (the reading has gone past its end). */
    fun covered(frames: List<TeachFrame>, endMs: Long): Boolean =
        frames.any { it.positionMs >= endMs }

    /**
     * A clean picture to send as "safe": at least [BACKGROUND_DISTANCE_MS] from every
     * scene in [scenes] (on-screen start/end), no kind at or over its threshold, and
     * already behind the screen ([positionMs]). The newest such picture, or null.
     */
    fun backgroundPick(frames: List<TeachFrame>, scenes: List<Pair<Long, Long>>, positionMs: Long): TeachFrame? =
        frames.filter { f ->
            f.positionMs < positionMs &&
                CleanStreamSceneRules.THRESHOLDS.all { (kind, t) -> (f.scores[kind] ?: 0f) < t } &&
                scenes.none { (a, b) -> f.positionMs > a - BACKGROUND_DISTANCE_MS && f.positionMs < b + BACKGROUND_DISTANCE_MS }
        }.maxByOrNull { it.positionMs }
}
