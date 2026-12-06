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
private const val FRAME_WIDTH = 320

/** Called on each progress tick. */
internal fun PlayerRuntimeController.checkCleanStreamAiHints(positionMs: Long) {
    val config = CleanStreamSettings.current
    if (config.editorKey.isBlank() || !config.aiHintsEnabled || cleanAiDisabled) return
    val key = cleanContentKey ?: return
    if (cleanAiKey != key) {
        // A new film or episode: start again
        cleanAiKey = key
        cleanAiFrames.clear()
        cleanAiLastSentSignature = null
        cleanAiChecks = 0
        cleanAiGrabFails = 0
        cleanAiWarned = false
        com.nuvio.tv.core.cleanstream.CleanStreamNudeNet.startNewTitle()
        cleanDiag("AI hints: on; checking the picture every 3 s (${if (isUsingMpvEngine()) "mpv player: the picture can't be checked" else "normal player"})")
    }
    if (!_uiState.value.isPlaying) return
    val now = SystemClock.elapsedRealtime()
    if (now - cleanAiLastFrameAt >= CleanStreamAiHintRules.FRAME_STEP_MS && !cleanAiBusy) {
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
                    val boxes = withContext(Dispatchers.Default) { CleanStreamNudeNet.detect(context, bitmap) }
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
                        maybeShowCleanStreamAiCard(positionMs)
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
        cleanDiag("AI hints: $cleanAiChecks checks, ${count["nudity"] ?: 0} nudity, ${count["sex"] ?: 0} sex, ${count["kissing"] ?: 0} kissing")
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
    if (recent.size < 2) return
    val kinds = recent.map { CleanStreamAiHintRules.classify(it) }
    val kind = listOf(
        com.nuvio.tv.core.cleanstream.AiFrameKind.SEX,
        com.nuvio.tv.core.cleanstream.AiFrameKind.NUDITY,
        com.nuvio.tv.core.cleanstream.AiFrameKind.KISSING,
    ).firstOrNull { k -> kinds.count { it == k } >= 2 } ?: return
    // Not for scenes that are already in the skip data
    if (cleanStreamBarMarks().any { !it.mute && positionMs in (it.startMs - 2_000)..(it.endMs + 2_000) }) return
    val startMs = (recent[kinds.indexOf(kind)].positionMs - 1_000L).coerceAtLeast(0L)
    val name = when (kind) {
        com.nuvio.tv.core.cleanstream.AiFrameKind.SEX -> "sex"
        com.nuvio.tv.core.cleanstream.AiFrameKind.NUDITY -> "nudity"
        else -> "kissing"
    }
    _uiState.update { it.copy(cleanAiCardKind = name, cleanAiCardStartMs = startMs) }
    cleanDiag("AI card: possible $name from ${formatDiagTime(startMs)}")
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

/** The frame on screen, about 320 px wide; null when it can't be copied (mpv, no surface). */
private suspend fun PlayerRuntimeController.grabCleanStreamFrame(): Bitmap? = withContext(Dispatchers.Main) {
    val playerView = exoPlayerView ?: return@withContext null
    if (isUsingMpvEngine()) return@withContext null
    val surface = findCleanStreamVideoSurface(playerView) ?: return@withContext null
    val width = surface.width.takeIf { it > 0 } ?: return@withContext null
    val height = surface.height.takeIf { it > 0 } ?: return@withContext null
    val outW = FRAME_WIDTH
    val outH = (FRAME_WIDTH.toFloat() * height / width).toInt().coerceAtLeast(1)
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
