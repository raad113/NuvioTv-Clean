package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import com.nuvio.tv.core.cleanstream.AiSceneFrame
import com.nuvio.tv.core.cleanstream.AiSceneKind
import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamSceneModel
import com.nuvio.tv.core.cleanstream.CleanStreamSceneRules
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanStreamSoundNotes
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/*
 * NuvioTv-Clean: the AI's pictures remembered per film and copy (the owner's choice, December 2026).
 *
 * From the screen the AI can only see a picture once it shows, so the blur comes up to a second
 * and a half late. The scored pictures around anything the AI flagged are saved on the TV
 * (per title, file name and size), and the next time that copy plays they are known before the
 * screen gets there: the blur starts and ends on time. The AI's scenes also go to the server as
 * hints ("nudity? / sex scene? / kissing? · AI" on the admin page), so an editor can turn them
 * into real scenes that every TV skips on time. No picture leaves the TV, only times and kinds.
 */

/** Pictures within this distance of a picture scoring at least [SAVE_NEAR_SCORE] are kept. */
private const val SAVE_AROUND_MS = 30_000L
private const val SAVE_NEAR_SCORE = 0.3f
/** Saved at most this often while playing (and when the film stops). */
private const val SAVE_EVERY_MS = 60_000L
/** Films remembered on this TV (the oldest are forgotten). */
private const val SAVED_FILMS = 200
private const val SAVED_DIR = "cleanstream_ai_saved"

/** Which film and copy the saved pictures belong to; null when the copy has no file name or size. */
private fun PlayerRuntimeController.cleanAiSavedKeyNow(): String? {
    val content = cleanContentKey ?: return null
    val copy = cleanStreamCopy() ?: return null
    val name = copy.name.takeIf { it.isNotBlank() } ?: return null
    val size = copy.size?.takeIf { it > 0 } ?: return null
    return "$content|$name|$size"
}

private fun cleanAiSavedFile(context: android.content.Context, key: String): File {
    val digest = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
    val name = digest.joinToString("") { "%02x".format(it) }
    return File(File(context.filesDir, SAVED_DIR), "$name.txt")
}

/** Which AI head scored the pictures: scores from another head are not used. */
private fun cleanAiHeadTag(): String = "${CleanStreamSceneModel.headVersion}/${CleanStreamSceneModel.firstHeadName}"

/**
 * Called when the AI filter starts on a film: loads the pictures saved for this copy into the
 * filter, so the blur knows them before the screen gets there.
 */
internal fun PlayerRuntimeController.loadCleanStreamAiSaved() {
    val key = cleanAiSavedKeyNow()
    cleanAiSavedKey = key
    cleanAiSavedPositions.clear()
    cleanAiSavedCount = 0
    cleanAiSavedLastAt = SystemClock.elapsedRealtime()
    cleanAiSentHintsSignature = null
    if (key == null) {
        cleanDiag("AI filter: this copy has no file name or size; what the AI finds is not remembered")
        return
    }
    val file = cleanAiSavedFile(context, key)
    val lines = runCatching { if (file.exists()) file.readLines() else emptyList() }.getOrDefault(emptyList())
    if (lines.isEmpty()) return
    if (lines.first() != "v1 ${cleanAiHeadTag()}") {
        cleanDiag("AI filter: saved pictures for this copy were scored by another AI version; not used")
        return
    }
    val frames = mutableListOf<AiSceneFrame>()
    val notScenes = mutableListOf<Pair<Long, Long>>()
    lines.drop(1).forEach { line ->
        val p = line.split(' ')
        when {
            p.size == 5 && p[0] == "f" -> {
                val pos = p[1].toLongOrNull() ?: return@forEach
                val k = p[2].toIntOrNull() ?: return@forEach
                val n = p[3].toIntOrNull() ?: return@forEach
                val s = p[4].toIntOrNull() ?: return@forEach
                frames += AiSceneFrame(pos, mapOf(
                    AiSceneKind.KISSING to k / 100f, AiSceneKind.NUDITY to n / 100f, AiSceneKind.SEX to s / 100f,
                ))
            }
            p.size == 3 && p[0] == "x" -> {
                val a = p[1].toLongOrNull() ?: return@forEach
                val b = p[2].toLongOrNull() ?: return@forEach
                notScenes += a to b
            }
        }
    }
    if (frames.isEmpty()) return
    synchronized(cleanAiSceneFrames) {
        val have = cleanAiSceneFrames.map { it.positionMs }.toHashSet()
        frames.filter { it.positionMs !in have }.forEach { cleanAiSceneFrames += it }
        cleanAiSavedPositions += frames.map { it.positionMs }
    }
    notScenes.forEach { if (it !in cleanAiNotScenes) cleanAiNotScenes += it }
    cleanAiSavedCount = frames.size
    val all = synchronized(cleanAiSceneFrames) { cleanAiSceneFrames.toList() }
    cleanAiScenes = CleanStreamSceneRules.scenes(all)
    runCatching { file.setLastModified(System.currentTimeMillis()) }
    cleanDiag("AI filter: ${frames.size} pictures remembered from an earlier viewing of this copy " +
        "(${cleanAiScenes.size} scene(s)), so the blur knows them ahead")
}

/** True for a picture saved from an earlier viewing (kept when the filter switches its way of reading). */
internal fun PlayerRuntimeController.isCleanStreamAiSavedFrame(frame: AiSceneFrame): Boolean =
    frame.positionMs in cleanAiSavedPositions

/** On each progress tick: saves (and sends the scenes as hints) once a minute while playing. */
internal fun PlayerRuntimeController.maybeSaveCleanStreamAiPictures() {
    val now = SystemClock.elapsedRealtime()
    if (now - cleanAiSavedLastAt < SAVE_EVERY_MS) return
    cleanAiSavedLastAt = now
    saveCleanStreamAiPictures()
    sendCleanStreamAiSceneHints()
}

/** Writes the pictures around anything flagged (on a thread of its own: it also runs when a film stops). */
internal fun PlayerRuntimeController.saveCleanStreamAiPictures() {
    val key = cleanAiSavedKey ?: return
    val frames = synchronized(cleanAiSceneFrames) { cleanAiSceneFrames.toList() }.sortedBy { it.positionMs }
    val flagged = frames.filter { f -> f.scores.values.any { it >= SAVE_NEAR_SCORE } }.map { it.positionMs }
    if (flagged.isEmpty()) return
    var j = 0
    val keep = frames.filter { f ->
        while (j < flagged.size && flagged[j] < f.positionMs - SAVE_AROUND_MS) j++
        j < flagged.size && flagged[j] <= f.positionMs + SAVE_AROUND_MS
    }
    if (keep.size == cleanAiSavedCount) return
    cleanAiSavedCount = keep.size
    val notScenes = synchronized(cleanAiNotScenes) { cleanAiNotScenes.toList() }
    val head = cleanAiHeadTag()
    val appContext = context.applicationContext
    Thread {
        runCatching {
            val file = cleanAiSavedFile(appContext, key)
            file.parentFile?.mkdirs()
            val text = buildString {
                append("v1 ").append(head).append('\n')
                keep.forEach { f ->
                    fun pct(k: AiSceneKind) = ((f.scores[k] ?: 0f) * 100).toInt().coerceIn(0, 100)
                    append("f ").append(f.positionMs).append(' ').append(pct(AiSceneKind.KISSING)).append(' ')
                        .append(pct(AiSceneKind.NUDITY)).append(' ').append(pct(AiSceneKind.SEX)).append('\n')
                }
                notScenes.forEach { (a, b) -> append("x ").append(a).append(' ').append(b).append('\n') }
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(file)
            // Only the newest films are kept
            file.parentFile?.listFiles { f -> f.name.endsWith(".txt") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(SAVED_FILMS)
                ?.forEach { it.delete() }
        }
    }.apply { name = "cleanstream ai saved"; priority = Thread.MIN_PRIORITY }.start()
}

/**
 * The AI's scenes go to the server as hints for an editor (admin page "Possible scenes to check",
 * "· AI"): confirmed by an editor, they become real scenes that every TV skips on time. Scenes
 * already in the skip data and ones the viewer said were not scenes are left out. The list
 * replaces this copy's earlier AI list on the server.
 */
private fun PlayerRuntimeController.sendCleanStreamAiSceneHints() {
    val content = cleanContentKey ?: return
    val notScenes = synchronized(cleanAiNotScenes) { cleanAiNotScenes.toList() }
    val known = (cleanSkips + cleanPending).filter { it.channel != "audio" }
        .map { (it.startMs + CleanStreamSettings.current.offsetMs) to (it.endMs + CleanStreamSettings.current.offsetMs) }
    val hints = cleanAiScenes
        .filterNot { s -> notScenes.any { (a, b) -> s.startMs < b && a < s.endMs } }
        .filterNot { s -> known.any { (a, b) -> s.startMs < b + 2_000 && a - 2_000 < s.endMs } }
        .map { s ->
            CleanStreamSoundNotes.Hint(s.startMs, s.endMs, s.kind.id,
                // The picture count lets the server share only scenes seen on 2 or more pictures
                listOf("AI scene filter, score %.2f, %d picture%s".format(
                    java.util.Locale.US, s.peak, s.pictures, if (s.pictures == 1) "" else "s")))
        }
    val signature = hints.joinToString { "${it.kind}${it.startMs}-${it.endMs}" }
    if (hints.isEmpty() || signature == cleanAiSentHintsSignature) return
    launchCleanStream("cleanstream ai scene hints") {
        val ref = cleanLocalRef ?: withTimeoutOrNull(30_000L) { cleanStreamLocalTimeline() } ?: return@launchCleanStream
        val sent = CleanStreamClient.sendHints(CleanStreamSettings.current.serverUrl, content, hints, ref, source = "ai")
        if (sent) cleanAiSentHintsSignature = signature
        cleanDiag("AI filter: ${hints.size} scene(s) ${if (sent) "sent as hints for an editor" else "could not be sent as hints"}")
    }
}
