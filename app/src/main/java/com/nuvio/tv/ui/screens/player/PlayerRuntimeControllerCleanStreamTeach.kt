package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanSkip
import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamSceneModel
import com.nuvio.tv.core.cleanstream.CleanStreamSceneTeaching
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.TeachBag
import com.nuvio.tv.core.cleanstream.TeachFrame

/*
 * NuvioTv-Clean: teaching the AI scene filter from an editor's answers (the owner's plan,
 * December 2026; rules in CleanStreamSceneTeaching). Only on TVs with an editor key and
 * only while the AI scene filter runs. What is sent: the embeddings (512 numbers each) of a
 * few pictures of the moment, the answer, the title and the file's name and size. Never a
 * picture, never the stream's link.
 */

/** A picture may wait this long for the reading to pass the end of its moment. */
private const val WAIT_MS = 3 * 60_000L

private fun isCleanStreamEditor(): Boolean = CleanStreamSettings.current.editorKey.isNotBlank()

/** Keeps a scored picture's numbers (editors only; the newest [CleanStreamSceneTeaching.KEEP_FRAMES]). */
internal fun PlayerRuntimeController.noteCleanStreamTeachFrame(positionMs: Long, result: CleanStreamSceneModel.Result) {
    if (!isCleanStreamEditor() || result.embeddings.isEmpty()) return
    val frame = TeachFrame(positionMs, result.embeddings.map { CleanStreamSceneTeaching.quantize(it) }, result.scores)
    synchronized(cleanTeachFrames) {
        cleanTeachFrames.removeAll { it.positionMs == positionMs }
        cleanTeachFrames.addLast(frame)
        while (cleanTeachFrames.size > CleanStreamSceneTeaching.KEEP_FRAMES) cleanTeachFrames.removeFirst()
    }
}

/** New film or filter stopped: forget the pictures and the waiting answers. */
internal fun PlayerRuntimeController.resetCleanStreamTeach() {
    synchronized(cleanTeachFrames) { cleanTeachFrames.clear() }
    synchronized(cleanTeachWaiting) { cleanTeachWaiting.clear() }
    cleanTeachDone.clear()
    cleanTeachLastBackgroundMs = -1L
}

/**
 * An editor's answer about [startMs]..[endMs] (on-screen times): [label] is "safe" or a kind,
 * [source] why ("mark", "right", "not_a_scene", "confirmed", "background"). It is sent once
 * the pictures of that moment have been read.
 */
internal fun PlayerRuntimeController.teachCleanStream(label: String, source: String, startMs: Long, endMs: Long) {
    if (!isCleanStreamEditor() || !CleanStreamSettings.current.aiScenesEnabled || endMs < startMs) return
    val key = "$label|$source|${startMs / 3_000}"
    if (!cleanTeachDone.add(key)) return
    synchronized(cleanTeachWaiting) {
        cleanTeachWaiting += TeachBag(label, source, startMs, endMs, emptyList())
    }
}

/** The editor answered on the scene card about [scene]: Right (a scene of its kind) or Not a scene. */
internal fun PlayerRuntimeController.teachCleanStreamFromCard(scene: CleanSkip?, right: Boolean) {
    if (scene == null || scene.channel == "audio") return
    val offset = CleanStreamSettings.current.offsetMs
    val label = if (right) {
        CleanStreamSceneTeaching.labelFor(scene.category, scene.severity) ?: return
    } else {
        CleanStreamSceneTeaching.SAFE
    }
    teachCleanStream(label, if (right) "right" else "not_a_scene", scene.startMs + offset, scene.endMs + offset)
}

/**
 * On each progress tick: confirmed scenes of the skip data that have been read become
 * examples by themselves, a clean moment is added now and then, and answers whose
 * pictures are ready are sent.
 */
internal fun PlayerRuntimeController.processCleanStreamTeach(positionMs: Long) {
    if (!isCleanStreamEditor()) return
    val contentKey = cleanContentKey ?: return
    val frames = synchronized(cleanTeachFrames) { cleanTeachFrames.toList() }
    if (frames.isEmpty()) return
    val offset = CleanStreamSettings.current.offsetMs
    val readTo = frames.maxOf { it.positionMs }

    // Confirmed scenes (sex, kissing, nudity) once the reading has passed them
    cleanSkips.filter { it.channel != "audio" }.forEach { s ->
        val label = CleanStreamSceneTeaching.labelFor(s.category, s.severity) ?: return@forEach
        if (s.endMs + offset <= readTo) teachCleanStream(label, "confirmed", s.startMs + offset, s.endMs + offset)
    }

    // Now and then a clean moment far from every scene, on films that have confirmed scenes
    if (cleanSkips.isNotEmpty() &&
        (cleanTeachLastBackgroundMs < 0 || positionMs - cleanTeachLastBackgroundMs >= CleanStreamSceneTeaching.BACKGROUND_EVERY_MS)
    ) {
        val scenes = (cleanSkips + cleanPending + cleanAiSceneSkips(withNudity = true))
            .filter { it.channel != "audio" }
            .map { (it.startMs + offset) to (it.endMs + offset) }
        CleanStreamSceneTeaching.backgroundPick(frames, scenes, positionMs)?.let { f ->
            cleanTeachLastBackgroundMs = positionMs
            teachCleanStream(CleanStreamSceneTeaching.SAFE, "background", f.positionMs, f.positionMs)
        }
    }

    // Answers whose pictures are read (or that waited long enough) go out
    val ready = synchronized(cleanTeachWaiting) {
        val out = cleanTeachWaiting.filter { bag ->
            CleanStreamSceneTeaching.covered(frames, bag.endMs) || positionMs > bag.endMs + WAIT_MS
        }
        cleanTeachWaiting.removeAll(out)
        out
    }.mapNotNull { bag ->
        val picked = CleanStreamSceneTeaching.pick(frames, bag.startMs, bag.endMs)
        if (picked.isEmpty()) null else bag.copy(frames = picked)
    }
    if (ready.isEmpty()) return
    val serverUrl = CleanStreamSettings.current.serverUrl
    val copy = cleanStreamCopy()
    launchCleanStream("cleanstream teach") {
        if (CleanStreamClient.teach(serverUrl, contentKey, ready, copy)) {
            cleanTeachSentCount += ready.size
            ready.forEach { cleanDiag("AI teaching: sent ${it.label} (${it.source}) ${formatDiagTime(it.startMs)}-${formatDiagTime(it.endMs)}, ${it.frames.size} pictures") }
        } else {
            cleanDiag("AI teaching: could not send ${ready.size} example(s)")
        }
    }
}

/** For the sync report. */
internal fun PlayerRuntimeController.cleanStreamTeachSummary(): String =
    if (!isCleanStreamEditor()) "" else "; teaching: $cleanTeachSentCount example(s) sent, ${synchronized(cleanTeachFrames) { cleanTeachFrames.size }} pictures kept"
