package com.nuvio.tv.ui.screens.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import com.nuvio.tv.core.cleanstream.AiFrame
import com.nuvio.tv.core.cleanstream.CleanStreamAiHintRules
import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamNudeNet
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/*
 * NuvioTv-Clean: AI scene hints for editors (docs/superpowers/specs/2026-12-02-ai-scene-hints-design.md).
 * While an editor with the setting on watches, the frame on screen is checked with
 * NudeNet every 3 s; possible nudity, sex and kissing go to the server as hints
 * (source "ai") for an editor to confirm on the admin page. Nothing is skipped
 * because of them, and no picture leaves the TV.
 */

private const val SEND_EVERY_MS = 30_000L

/**
 * NuvioTv-Clean: the picture checks run one at a time on a background-priority thread of their
 * own, so the player, its sound and the menus always come first (the film felt laggy, build 218).
 */
internal val cleanAiDispatcher by lazy {
    java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "cleanstream-ai-check").apply { isDaemon = true }
    }.asCoroutineDispatcher()
}

/**
 * The AI scene filter's own low-priority thread: sharing [cleanAiDispatcher] with the NudeNet
 * hints, its pictures waited behind 2-7 s checks and the blur from the screen lifted and came
 * back (Troy 6:00, build 226).
 */
internal val cleanAiSceneDispatcher by lazy {
    java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "cleanstream-ai-scenes").apply { isDaemon = true }
    }.asCoroutineDispatcher()
}
private const val FRAME_WIDTH = 320

/** Called on each progress tick. */
internal fun PlayerRuntimeController.checkCleanStreamAiHints(positionMs: Long) {
    cleanAiHintsActive = false
    val config = CleanStreamSettings.current
    if (config.editorKey.isBlank() || !config.aiHintsEnabled || cleanAiDisabled) return
    // NuvioTv-Clean: paused while "Find scenes with AI (test)" runs. Both on one TV made each check
    // take 3-5 s and the scene filter 2.4 s a picture, so the blur came late and the disk-cache
    // reader gave up as too slow (Troy, build 241)
    if (config.aiScenesEnabled) {
        if (!cleanAiHintsPausedNoted) {
            cleanAiHintsPausedNoted = true
            cleanDiag("AI hints: paused while \"Find scenes with AI\" runs (both at once slowed the TV)")
        }
        return
    }
    val key = cleanContentKey ?: return
    if (cleanAiKey != key) {
        // A new film or episode: start again
        cleanAiKey = key
        cleanAiFrames.clear()
        cleanAiLastSentSignature = null
        cleanAiChecks = 0
        cleanAiGrabFails = 0
        cleanAiWarned = false
        cleanAiBestExposed = 0f
        cleanAiBestExposedLabel = null
        cleanAiFaceFrames = 0
        cleanAiDarkFrames = 0
        cleanAiExposedFrames = 0
        cleanAiColourSum.fill(0L)
        cleanAiColourFrames = 0
        cleanAiBigLooks = 0
        cleanAiCheckMsTotal = 0L
        cleanAiModelRuns = 0
        cleanAiBlackFrames = 0
        cleanAiFirstCheckAt = 0L
        cleanAiBrightened = 0
        cleanAiBigMsTotal = 0L
        cleanAiBigBest = 0f
        cleanAiBigBestLabel = null
        cleanAiNextStepMs = CleanStreamAiHintRules.FRAME_STEP_MS
        cleanAiHintsStutterStopped = false
        com.nuvio.tv.core.cleanstream.CleanStreamNudeNet.startNewTitle()
        cleanDiag("AI hints: on; checking the picture every 3 s (${if (isUsingMpvEngine()) "mpv player: the picture can't be checked" else "normal player"})")
    }
    // Stopped for this film because the film stuttered (the owner's choice, December 2026)
    if (cleanAiHintsStutterStopped) return
    cleanAiHintsActive = true
    // The big model downloads once in the background (editors with the AI setting on)
    CleanStreamNudeNet.ensureBigModel(context)
    if (!_uiState.value.isPlaying) return
    val now = SystemClock.elapsedRealtime()
    if (now - cleanAiLastFrameAt >= cleanAiNextStepMs && !cleanAiBusy) {
        cleanAiLastFrameAt = now
        cleanAiBusy = true
        launchCleanStream("cleanstream ai frame") {
            try {
                val bitmap = grabCleanStreamFrame()
                if (bitmap == null) {
                    cleanAiGrabFails++
                    // Tell the editor once when the picture can't be checked at all
                    if (cleanAiGrabFails >= 5 && cleanAiChecks == 0 && !cleanAiWarned) {
                        cleanAiWarned = true
                        cleanDiag("AI hints: the picture can't be copied on this player (${cleanAiGrabFails} tries)")
                        showCleanStreamNotice(com.nuvio.tv.core.cleanstream.CleanText.t(
                            "AI scene check: can't see the picture with this player",
                            "فحص المشاهد بالذكاء الاصطناعي: لا يمكن رؤية الصورة في هذا المشغل",
                        ))
                    }
                }
                if (bitmap != null) {
                    // A nearly black copy (some HDR / Dolby Vision players give one) can't show anything
                    val colour = withContext(cleanAiDispatcher) { cleanStreamFrameColour(bitmap) }
                    val dark = colour.sum() < 18
                    if (dark) cleanAiDarkFrames++ else {
                        // Average colour of the copies, for the report: a Dolby Vision picture
                        // copied without its colour step looks green or purple
                        cleanAiColourSum[0] += colour[0]; cleanAiColourSum[1] += colour[1]; cleanAiColourSum[2] += colour[2]
                        cleanAiColourFrames++
                    }
                    // Dark scenes (and some 4K Dolby Vision copies) come out nearly black: brighten
                    // them first, or the check sees nothing (Troy: 46 of 52 frames dark, build 211)
                    val lit = withContext(cleanAiDispatcher) { brightenCleanStreamFrame(bitmap) }
                    if (lit !== bitmap) cleanAiBrightened++
                    // A nearly black frame has nothing to find: count it as a clean check without
                    // running the model (in Troy 76 of 129 frames were, and each cost a full check,
                    // so checks came only every 7 s, build 218)
                    val black = withContext(cleanAiDispatcher) { cleanStreamFrameHigh(bitmap) } in 0 until BLACK_FRAME_HIGH
                    val checkStarted = SystemClock.elapsedRealtime()
                    val boxes = if (black) {
                        cleanAiBlackFrames++
                        emptyList()
                    } else {
                        withContext(cleanAiDispatcher) { CleanStreamNudeNet.detectTiled(context, lit) }
                            ?.also { cleanAiCheckMsTotal += SystemClock.elapsedRealtime() - checkStarted; cleanAiModelRuns++ }
                    }
                    if (lit !== bitmap) lit.recycle()
                    bitmap.recycle()
                    val nudeNet = com.nuvio.tv.core.cleanstream.CleanStreamNudeNet
                    if (boxes == null) {
                        // The model can't load on this device, or 5 frames in a row failed:
                        // stop for this film (one bad frame no longer turns it off)
                        if (nudeNet.loadFailed || nudeNet.frameFailuresInRow >= 5) {
                            cleanAiDisabled = true
                            cleanDiag("AI hints: the picture check can't run on this device; turned off (${nudeNet.lastError})")
                        }
                    } else if (cleanAiKey == key) {
                        cleanAiFrames += AiFrame(positionMs, boxes)
                        cleanAiChecks++
                        if (cleanAiFirstCheckAt == 0L) cleanAiFirstCheckAt = SystemClock.elapsedRealtime()
                        noteCleanStreamAiFrame(positionMs, boxes)
                        maybeShowCleanStreamAiCard(positionMs)
                        // Something that may be nudity: the big model takes a second look on the
                        // side. It takes 16-20 s a look on a Google TV Streamer, so the checks go on
                        // meanwhile, and it can only add what it finds: in build 216 it held up the
                        // checks through Troy's scene and its "nothing" erased the small model's
                        // finding (December 2026)
                        val suspicious = boxes.filter { it.label in CleanStreamAiHintRules.EXPOSED_LABELS }.maxByOrNull { it.score }
                        if (suspicious != null && !cleanAiBigBusy && CleanStreamNudeNet.bigAvailable(context)) {
                            cleanAiBigBusy = true
                            launchCleanStream("cleanstream ai big look") {
                                try {
                                    val found = cleanStreamBigLook(positionMs, suspicious)
                                        ?.filter { it.label in CleanStreamAiHintRules.EXPOSED_LABELS }.orEmpty()
                                    if (found.isNotEmpty() && cleanAiKey == key) {
                                        synchronized(cleanAiFrames) {
                                            val i = cleanAiFrames.indexOfFirst { it.positionMs == positionMs }
                                            if (i >= 0) cleanAiFrames[i] = AiFrame(positionMs, cleanAiFrames[i].boxes + found)
                                        }
                                        noteCleanStreamAiBest(positionMs, found)
                                        maybeShowCleanStreamAiCard(positionMs)
                                    }
                                } finally {
                                    cleanAiBigBusy = false
                                }
                            }
                        }
                    }
                }
            } finally {
                cleanAiBusy = false
            }
        }
    }
    if (now - cleanAiLastSentAt >= SEND_EVERY_MS && cleanAiFrames.size >= 2) {
        cleanAiLastSentAt = now
        sendCleanStreamAiHints(key)
    }
}

/** Send the hints found so far (the whole list: it replaces this copy's earlier AI list). */
private fun PlayerRuntimeController.sendCleanStreamAiHints(key: String) {
    // A copy taken under the list's lock: frames are added from another coroutine
    val frames = synchronized(cleanAiFrames) { cleanAiFrames.toList() }
    launchCleanStream("cleanstream ai hints") {
        // Scenes already in the skip data are not worth a hint
        val known = cleanStreamBarMarks().filterNot { it.mute }
        val dismissed = synchronized(cleanAiDismissed) { cleanAiDismissed.toList() }
        val hints = CleanStreamAiHintRules.hints(frames)
            .filterNot { h -> known.any { it.startMs - 2_000 <= h.endMs && h.startMs <= it.endMs + 2_000 } }
            // The editor said "Not a scene" on the card
            .filterNot { h -> dismissed.any { it.first <= h.endMs && h.startMs <= it.second } }
        val count = hints.groupingBy { it.kind }.eachCount()
        cleanDiag("AI hints: $cleanAiChecks checks, ${count["nudity"] ?: 0} nudity, ${count["sex"] ?: 0} sex, ${count["kissing"] ?: 0} kissing" +
            " · seen: faces in $cleanAiFaceFrames, dark $cleanAiDarkFrames, exposed parts in $cleanAiExposedFrames" +
            (if (cleanAiColourFrames > 0) ", colour R${cleanAiColourSum[0] / cleanAiColourFrames} G${cleanAiColourSum[1] / cleanAiColourFrames} B${cleanAiColourSum[2] / cleanAiColourFrames}" else "") +
            ", brightened $cleanAiBrightened" +
            ", black (not checked) $cleanAiBlackFrames" +
            (if (cleanAiModelRuns > 0) ", ${cleanAiCheckMsTotal / cleanAiModelRuns} ms a check" else "") +
            (if (cleanAiChecks > 1 && cleanAiFirstCheckAt > 0L) ", one check every %.1f s".format(java.util.Locale.US, (SystemClock.elapsedRealtime() - cleanAiFirstCheckAt) / 1000f / cleanAiChecks) else "") +
            ", big model ${CleanStreamNudeNet.bigState}" +
            (if (cleanAiBigLooks > 0) " (${cleanAiBigLooks} looks, ${cleanAiBigMsTotal / cleanAiBigLooks} ms each, best " +
                (cleanAiBigBestLabel?.let { "%.2f %s at %s".format(java.util.Locale.US, cleanAiBigBest, it.lowercase(), formatDiagTime(cleanAiBigBestAtMs)) } ?: "none") + ")" else "") +
            ", best exposed " +
            (cleanAiBestExposedLabel?.let { "%.2f %s at %s".format(java.util.Locale.US, cleanAiBestExposed, it.lowercase(), formatDiagTime(cleanAiBestExposedAtMs)) } ?: "none"))
        val signature = hints.joinToString { "${it.kind}${it.startMs}-${it.endMs}" }
        if (hints.isEmpty() || signature == cleanAiLastSentSignature) return@launchCleanStream
        val ref = cleanLocalRef ?: withTimeoutOrNull(30_000L) { cleanStreamLocalTimeline() } ?: run {
            cleanDiag("AI hints: not sent, this copy has no fingerprint yet")
            return@launchCleanStream
        }
        val sent = CleanStreamClient.sendHints(CleanStreamSettings.current.serverUrl, key, hints, ref, source = "ai")
        if (sent) {
            val before = cleanAiLastSentSignature?.split(", ")?.size ?: 0
            cleanAiLastSentSignature = signature
            // A short note for the editor when something new was found
            if (hints.size > before) {
                showCleanStreamNotice(com.nuvio.tv.core.cleanstream.CleanText.t(
                    "AI: ${hints.size} possible scene(s) sent to the admin page",
                    "الذكاء الاصطناعي: أُرسل ${hints.size} مشهد محتمل إلى صفحة الإدارة",
                ))
            }
        }
        cleanDiag("AI hints: ${if (sent) "${hints.size} sent for an editor to check" else "could not be sent"}")
    }
}

/* ------------------------------------------------------------------ */
/* The card: "AI: possible kissing · ✂ Mark it · ✗ Not a scene · ✕"     */
/* ------------------------------------------------------------------ */

private const val AI_CARD_SHOW_MS = 15_000L
private const val AI_CARD_QUIET_MS = 30_000L

/**
 * The owner's request (December 2026): when the AI sees a possible scene while the
 * editor watches, a card offers to mark it at once. The AI only notices a scene a few
 * seconds in and can't know where it ends, so "Mark it" starts marking from where it
 * first saw it and the editor presses OK at the end (the kind is chosen already).
 */
private fun PlayerRuntimeController.maybeShowCleanStreamAiCard(positionMs: Long) {
    val ui = _uiState.value
    if (ui.cleanAiCardKind != null || cleanMarkStartMs != null) return
    // Never over another card: the scene card, the marking list, the finish or resume card
    if ((ui.cleanReview != null && ui.cleanReview.hidden != true) || ui.cleanShareEndsAt != null ||
        ui.cleanFinishAskShown || ui.cleanResumeOfferShown) return
    if (positionMs < cleanAiCardQuietUntilMs) return
    val recent = synchronized(cleanAiFrames) {
        cleanAiFrames.filter { it.positionMs in (positionMs - 9_000L)..positionMs }.sortedBy { it.positionMs }.takeLast(3)
    }
    if (recent.isEmpty()) return
    val kinds = recent.map { CleanStreamAiHintRules.classify(it) }
    // 2 of the last 3 checks agree (kissing: all 3), or the newest one alone is very sure of nudity
    val newest = recent.last()
    val kind = listOf(
        com.nuvio.tv.core.cleanstream.AiFrameKind.SEX,
        com.nuvio.tv.core.cleanstream.AiFrameKind.NUDITY,
        com.nuvio.tv.core.cleanstream.AiFrameKind.KISSING,
    ).firstOrNull { k -> kinds.count { it == k } >= (if (k == com.nuvio.tv.core.cleanstream.AiFrameKind.KISSING) 3 else 2) }
        ?: kinds.last().takeIf { it != com.nuvio.tv.core.cleanstream.AiFrameKind.KISSING && it != com.nuvio.tv.core.cleanstream.AiFrameKind.NONE && CleanStreamAiHintRules.strong(newest) }
        ?: return
    // Not for scenes that are already in the skip data
    if (cleanStreamBarMarks().any { !it.mute && positionMs in (it.startMs - 2_000)..(it.endMs + 2_000) }) return
    val startMs = (recent[kinds.indexOf(kind)].positionMs - 1_000L).coerceAtLeast(0L)
    val name = when (kind) {
        com.nuvio.tv.core.cleanstream.AiFrameKind.SEX -> "sex"
        com.nuvio.tv.core.cleanstream.AiFrameKind.NUDITY -> "nudity"
        else -> "kissing"
    }
    _uiState.update { it.copy(cleanAiCardKind = name, cleanAiCardStartMs = startMs) }
    // What the AI saw, so a wrong card can be understood from the sync report
    val why = recent.filterIndexed { i, _ -> kinds[i] == kind }
        .joinToString("; ") { "${formatDiagTime(it.positionMs)} ${CleanStreamAiHintRules.reason(it)}" }
    cleanDiag("AI card: possible $name from ${formatDiagTime(startMs)} ($why)")
    cleanAiCardJob?.cancel()
    cleanAiCardJob = launchCleanStream("cleanstream ai card") {
        kotlinx.coroutines.delay(AI_CARD_SHOW_MS)
        closeCleanStreamAiCard(quiet = true)
    }
}

/** The editor's answer on the AI card. */
internal fun PlayerRuntimeController.answerCleanStreamAiCard(answer: CleanStreamAiAnswer) {
    val kind = _uiState.value.cleanAiCardKind ?: return
    val startMs = _uiState.value.cleanAiCardStartMs ?: return
    val position = currentPlaybackPositionMs() ?: startMs
    closeCleanStreamAiCard(quiet = true)
    when (answer) {
        CleanStreamAiAnswer.MARK -> {
            // Start marking from where the AI first saw it; OK at the end, kind chosen already
            cleanMarkDefaultKind = when (kind) {
                "sex" -> CleanStreamMarkKind.SEX
                "nudity" -> CleanStreamMarkKind.NUDITY
                else -> CleanStreamMarkKind.KISSING
            }
            cleanMarkStartMs = startMs
            _uiState.update { it.copy(cleanStreamMarking = true, cleanStreamMarkStartMs = startMs) }
            showCleanStreamNotice(important = true, text = com.nuvio.tv.core.cleanstream.CleanText.t(
                "Marking from ${formatDiagTime(startMs)}. When it ends, press OK.",
                "التحديد من ${formatDiagTime(startMs)}. عند نهايته اضغط OK.",
            ))
        }
        CleanStreamAiAnswer.NOT_A_SCENE -> {
            // Not sent as a hint, and no card for this part again
            cleanAiDismissed += (startMs - 2_000L) to (position + 20_000L)
            // Teaches the scene filter too, when it ran (editors only)
            teachCleanStream(com.nuvio.tv.core.cleanstream.CleanStreamSceneTeaching.SAFE, "not_a_scene", startMs, position)
            cleanAiCardQuietUntilMs = position + AI_CARD_QUIET_MS
        }
        CleanStreamAiAnswer.CLOSE -> Unit
    }
}

private fun PlayerRuntimeController.closeCleanStreamAiCard(quiet: Boolean) {
    cleanAiCardJob?.cancel()
    cleanAiCardJob = null
    if (quiet) cleanAiCardQuietUntilMs = (currentPlaybackPositionMs() ?: 0L) + AI_CARD_QUIET_MS
    _uiState.update { it.copy(cleanAiCardKind = null, cleanAiCardStartMs = null) }
}

enum class CleanStreamAiAnswer { MARK, NOT_A_SCENE, CLOSE }

/**
 * The big model's look at the moment the small one found [suspicious]: the frame is copied
 * again 640 px high and the square around the suspicious part is checked at full size.
 * Boxes come back as fractions of the whole frame; null when it can't run.
 */
private suspend fun PlayerRuntimeController.cleanStreamBigLook(
    positionMs: Long,
    suspicious: com.nuvio.tv.core.cleanstream.AiBox,
): List<com.nuvio.tv.core.cleanstream.AiBox>? {
    val frame = grabCleanStreamFrame(BIG_FRAME_SIDE) ?: return null
    return try {
        withContext(cleanAiDispatcher) {
            val w = frame.width
            val h = frame.height
            val started = SystemClock.elapsedRealtime()
            val lit = brightenCleanStreamFrame(frame)
            val boxes = if (w > h) {
                val centre = ((suspicious.x + suspicious.w / 2) * w).toInt()
                val left = (centre - h / 2).coerceIn(0, w - h)
                val part = Bitmap.createBitmap(lit, left, 0, h, h)
                try {
                    CleanStreamNudeNet.detectBig(context, part)?.map { b -> b.copy(x = (left + b.x * h) / w, w = b.w * h / w) }
                } finally {
                    if (part !== lit) part.recycle()
                }
            } else {
                CleanStreamNudeNet.detectBig(context, lit)
            }
            if (lit !== frame) lit.recycle()
            if (boxes != null) {
                cleanAiBigLooks++
                cleanAiBigMsTotal += SystemClock.elapsedRealtime() - started
                val best = boxes.filter { it.label in CleanStreamAiHintRules.EXPOSED_LABELS }.maxByOrNull { it.score }
                if (best != null && best.score > cleanAiBigBest) {
                    cleanAiBigBest = best.score
                    cleanAiBigBestLabel = best.label
                    cleanAiBigBestAtMs = positionMs
                }
            }
            boxes
        }
    } finally {
        frame.recycle()
    }
}

private const val BIG_FRAME_SIDE = 640

/** Keeps the surest exposed part seen so far, for the report. */
private fun PlayerRuntimeController.noteCleanStreamAiBest(positionMs: Long, boxes: List<com.nuvio.tv.core.cleanstream.AiBox>) {
    val exposed = boxes.filter { it.label in CleanStreamAiHintRules.EXPOSED_LABELS }.maxByOrNull { it.score } ?: return
    if (exposed.score > cleanAiBestExposed) {
        cleanAiBestExposed = exposed.score
        cleanAiBestExposedLabel = exposed.label
        cleanAiBestExposedAtMs = positionMs
    }
}

/** Notes what one frame showed (for the report) and chooses when the next check comes. */
private fun PlayerRuntimeController.noteCleanStreamAiFrame(positionMs: Long, boxes: List<com.nuvio.tv.core.cleanstream.AiBox>) {
    if (boxes.any { it.label.startsWith("FACE_") && it.score >= 0.5f }) cleanAiFaceFrames++
    val exposed = boxes.filter { it.label in CleanStreamAiHintRules.EXPOSED_LABELS }.maxByOrNull { it.score }
    if (exposed != null) cleanAiExposedFrames++
    noteCleanStreamAiBest(positionMs, boxes)
    // Something that may be nudity (even a weak score): look again in 1 s instead of 3 s,
    // so a short scene still gets the 2 frames the rules need
    cleanAiNextStepMs = if (exposed != null) 1_000L else CleanStreamAiHintRules.FRAME_STEP_MS
}

/**
 * A dark frame made brighter for the check: when the brightest parts (98th percentile) are
 * below 180 of 255, every pixel is multiplied so they reach about 180 (at most 6 times).
 * Returns the same bitmap when it is bright enough, or a new one.
 */
internal fun brightenCleanStreamFrame(bitmap: Bitmap): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return bitmap
    val high = cleanStreamFrameHigh(bitmap)
    if (high < 0) return bitmap
    // Already bright enough, or truly black (nothing to bring out)
    // Nearly black frames are mostly noise once brightened, which the model took for skin
    // (build 214): leave them, and brighten the rest at most 4 times
    if (high >= 180 || high < BLACK_FRAME_HIGH) return bitmap
    val gain = (180f / high).coerceAtMost(4f)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val paint = android.graphics.Paint().apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setScale(gain, gain, gain, 1f) })
    }
    android.graphics.Canvas(out).drawBitmap(bitmap, 0f, 0f, paint)
    return out
}

/** Below this (brightest parts, 0-255) a frame is nearly black: nothing to see or brighten. */
internal const val BLACK_FRAME_HIGH = 30

/** How bright the brightest parts of [bitmap] are (98th percentile of a grid of points, 0-255); -1 when empty. */
internal fun cleanStreamFrameHigh(bitmap: Bitmap): Int {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return -1
    val values = ArrayList<Int>(64 * 36)
    val stepX = maxOf(1, w / 64)
    val stepY = maxOf(1, h / 36)
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val p = bitmap.getPixel(x, y)
            values += maxOf((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
            x += stepX
        }
        y += stepY
    }
    if (values.isEmpty()) return -1
    values.sort()
    return values[(values.size * 98 / 100).coerceAtMost(values.lastIndex)]
}

/** Average red, green and blue (0-255) of the copied frame, from a grid of points. */
private fun cleanStreamFrameColour(bitmap: Bitmap): IntArray {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return intArrayOf(0, 0, 0)
    var r = 0L
    var g = 0L
    var b = 0L
    var n = 0
    val stepX = maxOf(1, w / 32)
    val stepY = maxOf(1, h / 18)
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val p = bitmap.getPixel(x, y)
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
            n++
            x += stepX
        }
        y += stepY
    }
    if (n == 0) return intArrayOf(0, 0, 0)
    return intArrayOf((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
}

/** The frame on screen, 320 px high (wide films are checked in square parts); null when it can't be copied (mpv, no surface). */
internal suspend fun PlayerRuntimeController.grabCleanStreamFrame(shortSide: Int = FRAME_WIDTH): Bitmap? = withContext(Dispatchers.Main) {
    val playerView = exoPlayerView ?: return@withContext null
    if (isUsingMpvEngine()) return@withContext null
    val surface = findCleanStreamVideoSurface(playerView) ?: return@withContext null
    val width = surface.width.takeIf { it > 0 } ?: return@withContext null
    val height = surface.height.takeIf { it > 0 } ?: return@withContext null
    // NuvioTv-Clean: 320 px on the short side, so each square part of a wide film reaches the
    // model at full size (a 2.39:1 film copied 320 px wide was only 134 px high: people were tiny)
    val outH: Int
    val outW: Int
    if (width >= height) {
        outH = shortSide
        outW = (shortSide.toFloat() * width / height).toInt().coerceAtLeast(1)
    } else {
        outW = shortSide
        outH = (shortSide.toFloat() * height / width).toInt().coerceAtLeast(1)
    }
    when (surface) {
        is TextureView -> runCatching { surface.getBitmap(outW, outH) }.getOrNull()
        is SurfaceView -> {
            if (!surface.holder.surface.isValid) return@withContext null
            val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val ok = withTimeoutOrNull(2_000L) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        PixelCopy.request(surface, bitmap, { result ->
                            if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
                        }, Handler(Looper.getMainLooper()))
                    }.onFailure { if (cont.isActive) cont.resume(false) }
                }
            } == true
            if (ok) bitmap else { bitmap.recycle(); null }
        }
        else -> null
    }
}

private fun findCleanStreamVideoSurface(view: View): View? = when (view) {
    is SurfaceView, is TextureView -> view
    is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findCleanStreamVideoSurface(view.getChildAt(it)) }
    else -> null
}
