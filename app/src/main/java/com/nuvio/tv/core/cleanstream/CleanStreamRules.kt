package com.nuvio.tv.core.cleanstream

import java.io.File
import java.security.MessageDigest

/*
 * NuvioTv-Clean: the player's skip decisions, kept free of Android code so
 * they can be checked by unit tests (CleanStreamRulesTest). The player files
 * (PlayerRuntimeControllerCleanStream*.kt) call these instead of deciding
 * inline.
 */

/** Where a title's skips came from. */
enum class SkipsSource {
    /** The skip server answered (with scenes, or with none for this title). */
    SERVER,

    /** The server could not be reached; the copy saved on this TV last time is used. */
    SAVED,

    /** The server could not be reached and nothing was saved: nothing will be skipped. */
    FAILED,
}

object CleanStreamRules {
    /** Waits between attempts to load the skips again after a failure (about 9 minutes in all). */
    val RETRY_DELAYS_MS: List<Long> = listOf(15_000L, 30_000L, 60_000L, 120_000L, 300_000L)

    /** A marked scene shorter than this is not sent. */
    const val MIN_MARK_MS = 1_000L

    /**
     * True when an HTTP status from the skip server is a real answer about
     * the title. 404 means the server knows nothing about it, which is the
     * same as "no scenes". Anything else (no connection, a timeout, a server
     * error, a rejected key) is a failure: the viewer must be told that
     * nothing will be skipped, not shown "no scenes".
     */
    fun serverAnswered(httpCode: Int): Boolean = httpCode in 200..299 || httpCode == 404

    /**
     * The scenes this profile acts on by itself. Profiles that skip by
     * themselves (children's) skip unconfirmed scenes too, so they stay
     * protected while the data is checked. Profiles with the scene card
     * (adults) get confirmed scenes plus unconfirmed word mutes, which cost
     * nothing if they were marked wrongly; their other unconfirmed scenes are
     * offered on the card instead.
     */
    /**
     * Whether the scene card asks about [scene] (the profile chose "Ask" for its kind in
     * "What to skip"); otherwise it is skipped by itself. A scene of no known kind follows
     * the profile's own way ([profileAsks]: adults' card). Word mutes are never asked.
     */
    fun asks(scene: CleanSkip, askKinds: Set<String>, profileAsks: Boolean): Boolean {
        if (scene.channel == "audio") return false
        val kind = CleanStreamFilterChoices.kindOf(scene.category, scene.severity) ?: return profileAsks
        return kind.name in askKinds
    }

    fun candidates(skipsByThemselves: Boolean, confirmed: List<CleanSkip>, pending: List<CleanSkip>): List<CleanSkip> =
        // One viewer's unconfirmed mark waits for a second viewer or an editor before
        // children skip it (so nobody can cut up films alone); word mutes always apply
        if (skipsByThemselves) confirmed + pending.filter { it.forChildren || it.channel == "audio" }
        else confirmed + pending.filter { it.channel == "audio" }

    /**
     * The scene playing at [positionMs], with the viewer's timing adjustment
     * ([offsetMs]) and safety margin ([marginMs]) applied. It stops
     * [endMarginMs] before the padded end, because a skip lands just after
     * the end anyway.
     */
    fun activeScene(
        positionMs: Long,
        candidates: List<CleanSkip>,
        offsetMs: Long,
        marginMs: Long,
        endMarginMs: Long,
        isDisabled: (CleanSkip) -> Boolean = { false },
    ): CleanSkip? {
        val playing = candidates.filter {
            positionMs >= it.startMs + offsetMs - marginMs &&
                positionMs < it.endMs + offsetMs + marginMs - endMarginMs &&
                !isDisabled(it)
        }
        // A scene to skip wins over a word mute at the same moment: otherwise a mute
        // listed first would hide an overlapping nudity or sex scene and it would play
        return playing.firstOrNull { it.channel != "audio" } ?: playing.firstOrNull()
    }

    /**
     * The word mute playing at [positionMs] (channel "audio"), looked up on its own
     * so it still mutes while an overlapping scene is shown on the scene card.
     */
    fun activeMute(
        positionMs: Long,
        candidates: List<CleanSkip>,
        offsetMs: Long,
        marginMs: Long,
        endMarginMs: Long,
        isDisabled: (CleanSkip) -> Boolean = { false },
    ): CleanSkip? = activeScene(positionMs, candidates.filter { it.channel == "audio" }, offsetMs, marginMs, endMarginMs, isDisabled)

    /** Where a skip of [scene] lands: just after its padded end, never past the video's end. */
    fun skipTarget(scene: CleanSkip, offsetMs: Long, marginMs: Long, durationMs: Long): Long =
        (scene.endMs + offsetMs + marginMs + 50).coerceIn(0L, if (durationMs > 0) durationMs else Long.MAX_VALUE)

    /**
     * Like [skipTarget], but when the landing point is inside another scene to skip
     * (scenes back to back, or overlapping once padded), it jumps past that one too.
     * Without this the second scene would play for a moment, because the player
     * waits a little after each jump before it jumps again.
     */
    fun skipTargetThrough(
        scene: CleanSkip,
        candidates: List<CleanSkip>,
        offsetMs: Long,
        marginMs: Long,
        endMarginMs: Long,
        durationMs: Long,
        isDisabled: (CleanSkip) -> Boolean = { false },
    ): Long {
        val skippable = candidates.filter { it.channel != "audio" }
        var target = skipTarget(scene, offsetMs, marginMs, durationMs)
        // Each step moves forward, so this ends; the limit is only a safety net
        repeat(skippable.size) {
            val next = activeScene(target, skippable, offsetMs, marginMs, endMarginMs, isDisabled) ?: return target
            val further = skipTarget(next, offsetMs, marginMs, durationMs)
            if (further <= target) return target
            target = further
        }
        return target
    }

    /**
     * The times to send for a scene the viewer marked from [startPositionMs]
     * to [endPositionMs] on this TV, as they are on the reference copy (this
     * TV's timing adjustment removed). Null when it is too short to send.
     */
    fun markedSpan(startPositionMs: Long, endPositionMs: Long, offsetMs: Long): Pair<Long, Long>? {
        if (endPositionMs - startPositionMs < MIN_MARK_MS) return null
        val start = (startPositionMs - offsetMs).coerceAtLeast(0L)
        val end = (endPositionMs - offsetMs).coerceAtLeast(start + MIN_MARK_MS)
        return start to end
    }

    /**
     * True when a scrub-preview frame covering [windowStartMs]..[windowEndMs] (playback
     * times) shows any part of a flagged scene, padded by the safety margin. Such frames
     * are covered up on every profile: a still from a nudity scene is as bad as the scene.
     * Word mutes ("audio") show nothing, so they don't count.
     */
    fun hidesPreviewFrame(
        windowStartMs: Long,
        windowEndMs: Long,
        scenes: List<CleanSkip>,
        offsetMs: Long,
        marginMs: Long,
        isDisabled: (CleanSkip) -> Boolean = { false },
    ): Boolean = scenes.any {
        it.channel != "audio" && !isDisabled(it) &&
            windowStartMs < it.endMs + offsetMs + marginMs &&
            windowEndMs > it.startMs + offsetMs - marginMs
    }

    /**
     * Children's profiles are paused when the skips could not be loaded at
     * all, so a film never plays unfiltered without a grown-up deciding to
     * go on (pressing Play). A saved copy is good enough to keep playing.
     */
    fun pauseForMissingSkips(source: SkipsSource, skipsByThemselves: Boolean): Boolean =
        skipsByThemselves && source == SkipsSource.FAILED
}

/**
 * The last skip list downloaded for each title and filter setting, kept on
 * the TV so a title still has its skips when the server can't be reached.
 * Each entry is one small JSON file (the server's answer as it came).
 */
class CleanStreamSavedSkips(private val dir: File, private val maxEntries: Int = 300) {

    /** A saved answer and when it was saved (milliseconds since 1970). */
    data class Saved(val body: String, val savedAtMs: Long)

    fun save(contentId: String, filterKey: String, body: String) {
        runCatching {
            dir.mkdirs()
            val file = File(dir, fileName(contentId, filterKey))
            val temp = File(dir, file.name + ".tmp")
            temp.writeText(body, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
            trim()
        }
    }

    fun load(contentId: String, filterKey: String): Saved? = runCatching {
        val file = File(dir, fileName(contentId, filterKey))
        if (!file.isFile) null else Saved(file.readText(Charsets.UTF_8), file.lastModified())
    }.getOrNull()

    /** Keep only the newest [maxEntries] titles. */
    private fun trim() {
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return
        if (files.size <= maxEntries) return
        files.sortedByDescending { it.lastModified() }.drop(maxEntries).forEach { it.delete() }
    }

    companion object {
        /** A safe file name for a title and filter setting. */
        fun fileName(contentId: String, filterKey: String): String {
            val digest = MessageDigest.getInstance("SHA-1").digest("$contentId|$filterKey".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) } + ".json"
        }
    }
}

/**
 * One flagged scene on the copy the skip data was made for.
 * (Kept here, free of Android code, so the rules above can be tested.)
 */
data class CleanSkip(
    val startMs: Long,
    val endMs: Long,
    val channel: String,
    val label: String,
    /** Server segment ids behind this skip, used for confirming or rejecting it. */
    val ids: List<String> = emptyList(),
    /** Timing fingerprint of the copy the skip was marked on (null if unknown). */
    val refId: String? = null,
    /** Length of that copy in milliseconds (null if unknown). */
    val durationMs: Long? = null,
    /** The server's category: "sex", "nudity", "violence", "language"... */
    val category: String = "",
    /** The server's severity: "low", "medium", "high" (kissing is sex/low). */
    val severity: String = "",
    /**
     * Unconfirmed only: viewers said "Not a scene" and it waits for the admin or an
     * editor. Children's profiles still skip it; adults are no longer asked.
     */
    val disputed: Boolean = false,
    /**
     * Unconfirmed only: children's profiles skip it straight away (imported scenes).
     * False for one viewer's mark that no second viewer or editor has agreed with yet.
     * True when the server doesn't say (older servers).
     */
    val forChildren: Boolean = true,
    /** Found by the AI on this TV (CleanStreamSceneRules), not in the skip data. */
    val ai: Boolean = false,
) {
    val key: String get() = "$startMs-$endMs"
}
