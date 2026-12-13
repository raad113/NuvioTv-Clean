package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.AiScene
import com.nuvio.tv.core.cleanstream.AiSceneKind
import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.SharedAiScene
import com.nuvio.tv.core.cleanstream.TimingRef
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/*
 * NuvioTv-Clean: AI scenes shared between TVs (the owner's choice, December 2026).
 *
 * What one TV's AI finds goes to the server as hints (PlayerRuntimeControllerCleanStreamAiSaved.kt),
 * each with the fingerprint of the copy it was seen on. The server hands them to every TV with the
 * skip list ("aiScenes"), so a film one viewer watched with the AI on is blurred on time for
 * everyone, even with the AI switched off. Another version of the film (another cut, frame rate or
 * intro) is lined up by its subtitle timing, as marked scenes are (CleanStreamAligner).
 * They are blurred, never skipped, on adults' profiles; children's profiles skip kissing and sex
 * and blur nudity, as for this TV's own AI scenes. "Not a scene" reports them: an editor's answer
 * removes one for everyone, otherwise two TVs must say so.
 */

/** Rounds of waiting for this copy's timing (subtitles load a little after the film starts). */
private const val PLACE_ROUNDS = 10
private const val PLACE_ROUND_MS = 30_000L
/** Copies whose lengths differ by at most this are taken as the same timing when nothing better is known. */
private const val SAME_LENGTH_MS = 1_500L

/** Called with each skip list: places the AI scenes other TVs found on this copy. */
internal fun PlayerRuntimeController.useCleanStreamSharedAi(scenes: List<SharedAiScene>) {
    if (scenes == cleanSharedAiRaw && cleanSharedAi.isNotEmpty()) return
    cleanSharedAiJob?.cancel()
    cleanSharedAiRaw = scenes
    cleanSharedAi = emptyList()
    cleanSharedAiWrong.clear()
    cleanSharedAiHow = null
    // With this TV's AI off, nothing else clears the previous title's "Not a scene" answers
    if (cleanAiScanStream == null) cleanAiNotScenes.clear()
    if (scenes.isEmpty()) return
    cleanSharedAiHow = "waiting for this copy's timing"
    val requestKey = cleanSkipsKey
    cleanSharedAiJob = launchCleanStream("cleanstream shared ai") {
        val serverUrl = CleanStreamSettings.current.serverUrl
        val refs = scenes.map { it.refId }.distinct()
            .associateWith { CleanStreamClient.fetchRef(serverUrl, it) }
        for (round in 0 until PLACE_ROUNDS) {
            if (round > 0) delay(PLACE_ROUND_MS)
            if (cleanSkipsKey != requestKey) return@launchCleanStream
            val duration = currentPlaybackDurationMs().takeIf { it > 0 }
            val local = withTimeoutOrNull(30_000L) { cleanStreamLocalTimeline() }
            val how = mutableMapOf<String, Int>()
            val placed = scenes.mapNotNull { s ->
                val (way, transform) = placeSharedAiScene(s, refs[s.refId], local, duration) ?: return@mapNotNull null
                how[way] = (how[way] ?: 0) + 1
                val kind = AiSceneKind.of(s.kind) ?: return@mapNotNull null
                AiScene(kind, transform(s.startMs), transform(s.endMs), 1f) to s
            }
            if (cleanSkipsKey != requestKey) return@launchCleanStream
            cleanSharedAi = placed
            val left = scenes.size - placed.size
            cleanSharedAiHow = how.entries.joinToString { "${it.value} ${it.key}" } +
                (if (left > 0) ", $left not placed yet" else "") +
                (if (local == null) ", no subtitle timing for this copy yet" else "")
            cleanDiag("Shared AI scenes: ${placed.size} of ${scenes.size} placed on this copy (${cleanSharedAiHow})")
            // A placement by this copy's own timing is final; length matches are redone once it is known
            if (local != null || duration == null && round >= 3) break
        }
    }
}

/**
 * Where a scene from another TV falls on this copy: the way it was placed and the time mapping,
 * or null when it can't be placed safely (then it is left out rather than blurring the wrong moment).
 */
private fun placeSharedAiScene(
    scene: SharedAiScene,
    ref: TimingRef?,
    local: TimingRef?,
    durationMs: Long?,
): Pair<String, (Long) -> Long>? {
    if (local != null && local.id() == scene.refId) return "on this very copy" to { t: Long -> t }
    if (local != null && ref != null) {
        CleanStreamAligner.transformAt(local, ref, scene.startMs)?.let { tr ->
            return "lined up by subtitles" to { t: Long -> tr.map(t) }
        }
    }
    if (ref != null) {
        CleanStreamAligner.frameRateTransform(durationMs, ref.durationMs)?.let { tr ->
            return "by frame rate" to { t: Long -> tr.map(t) }
        }
        val refLength = ref.durationMs
        if (durationMs != null && refLength != null && abs(durationMs - refLength) <= SAME_LENGTH_MS) {
            return "same length" to { t: Long -> t }
        }
    }
    return null
}

/**
 * The shared scenes in effect now (on this copy's own time): without the ones the viewer said were
 * wrong in this playback.
 */
internal fun PlayerRuntimeController.cleanSharedAiScenesNow(): List<AiScene> {
    val placed = cleanSharedAi
    if (placed.isEmpty()) return emptyList()
    val wrong = synchronized(cleanSharedAiWrong) { cleanSharedAiWrong.toSet() }
    val notScenes = synchronized(cleanAiNotScenes) { cleanAiNotScenes.toList() }
    return placed.map { it.first }
        .filter { it.key !in wrong }
        .filterNot { s -> notScenes.any { (a, b) -> s.startMs < b && a < s.endMs } }
}

/**
 * The viewer said a scene around [startMs]-[endMs] (this copy's time) was not a scene: shared AI
 * scenes there stop for this playback and are reported to the server (an editor's answer removes
 * them for everyone; a viewer's counts as one of two votes). Returns how many were hit.
 */
internal fun PlayerRuntimeController.reportCleanStreamSharedAiWrong(startMs: Long, endMs: Long): Int {
    val hit = cleanSharedAi.filter { (s, _) -> s.startMs < endMs && startMs < s.endMs }
    if (hit.isEmpty()) return 0
    hit.forEach { cleanSharedAiWrong += it.first.key }
    val content = cleanContentKey ?: return hit.size
    launchCleanStream("cleanstream shared ai wrong") {
        val serverUrl = CleanStreamSettings.current.serverUrl
        hit.forEach { (placed, shared) ->
            val removed = CleanStreamClient.reportAiSceneWrong(serverUrl, content, shared)
            cleanDiag("Shared AI scene ${placed.kind.id} ${formatDiagTime(placed.startMs)}-${formatDiagTime(placed.endMs)} " +
                if (removed) "removed for everyone" else "reported as not a scene")
        }
    }
    return hit.size
}

/**
 * The viewer said this TV's own AI scene around [startMs]-[endMs] (this copy's time) was not a
 * scene. It may already have gone to the server as a hint and be shared with every TV, so it is
 * reported on this copy's fingerprint: an editor's answer removes it for everyone and keeps it out
 * of later lists; a viewer's counts as one of two votes.
 */
internal fun PlayerRuntimeController.reportCleanStreamOwnAiWrong(startMs: Long, endMs: Long) {
    val own = cleanAiScenes.filter { it.startMs < endMs && startMs < it.endMs }
    if (own.isEmpty()) return
    val content = cleanContentKey ?: return
    launchCleanStream("cleanstream own ai wrong") {
        val ref = cleanLocalRef ?: withTimeoutOrNull(30_000L) { cleanStreamLocalTimeline() } ?: return@launchCleanStream
        val refId = ref.id()
        val serverUrl = CleanStreamSettings.current.serverUrl
        own.forEach { s ->
            val removed = CleanStreamClient.reportAiSceneWrong(serverUrl, content, SharedAiScene(refId, s.startMs, s.endMs, s.kind.id))
            cleanDiag("AI scene ${s.kind.id} ${formatDiagTime(s.startMs)}-${formatDiagTime(s.endMs)} (this TV's) " +
                if (removed) "removed for everyone" else "reported as not a scene")
        }
    }
}

/** The sync report's line about shared AI scenes. */
internal fun PlayerRuntimeController.cleanSharedAiSummary(): String {
    val raw = cleanSharedAiRaw
    if (raw.isEmpty()) return "Shared AI scenes: none for this title"
    val placed = cleanSharedAi
    val wrong = synchronized(cleanSharedAiWrong) { cleanSharedAiWrong.size }
    return "Shared AI scenes: ${raw.size} from other TVs, ${placed.size} placed (${cleanSharedAiHow ?: "not yet"})" +
        (if (wrong > 0) ", $wrong said wrong here" else "") +
        placed.take(8).joinToString("") { (s, _) -> "\n  ${s.kind.id} ${formatDiagTime(s.startMs)}-${formatDiagTime(s.endMs)}" }
}
