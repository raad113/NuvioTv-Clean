package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanSkip
import com.nuvio.tv.core.cleanstream.CleanStreamClient
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/*
 * NuvioTv-Clean: the scene card (profiles that skip with a button, i.e. adults).
 *
 * One small card in the bottom-right corner for every flagged scene, confirmed
 * or not, so there is a single way to act on a scene:
 *   while it plays:  Skip  /  Right (unconfirmed only)  /  Wrong  /  x
 *   Wrong opens:     Not a scene  /  Wrong time  /  x
 *   after it played without an answer (unconfirmed only): Right / Wrong / x
 * The card does not take the focus, so OK still pauses and the arrows still
 * seek; pressing Down moves the focus to the card (see cleanStreamShieldKey).
 * Profiles that skip by themselves (children) never see the card.
 */

/** The scene card's content. */
data class CleanStreamReviewPrompt(
    /** The scene's first server id (or its times when it has none). */
    val segmentId: String,
    /** Short kind of scene, e.g. "Nudity". */
    val label: String,
    /** True while the scene plays; false for "Was it right?" after it. */
    val ask: Boolean = true,
    /** End of the scene on this copy, to skip to. */
    val endMs: Long = 0L,
    /** The scene is confirmed (no "Right" button). */
    val confirmed: Boolean = false,
    /** "Wrong" was pressed: show "Not a scene / Wrong time". */
    val wrongChoice: Boolean = false,
    /** Just skipped: for a few seconds offer "Go back" and "Wrong". */
    val skipped: Boolean = false,
    /** Start of the scene on this copy, for "Go back". */
    val startMs: Long = 0L,
    /** "Don't skip" was pressed: hidden while the scene plays, asked about when it ends. */
    val hidden: Boolean = false,
    /** Validation mode: no card while it plays (only a tag naming it), "Was it right?" after it. */
    val validating: Boolean = false,
    /** AI nudity on an adult's "Ask": "Hide it" (blur the rest) instead of Skip. */
    val hideInstead: Boolean = false,
    /**
     * "Right" or "Not a scene" was just pressed: for a few seconds the card offers "↩ Undo"
     * before anything is sent (a press meant for the card before can land on the new one).
     */
    val sent: CleanStreamAnswer? = null,
)

/** The viewer's answer on the scene card. */
enum class CleanStreamAnswer { SKIP, KEEP, CONFIRM, WRONG, NOT_A_SCENE, WRONG_TIME, GO_BACK, DISMISS, UNDO }

/** How long "Confirmed · ↩ Undo" waits before the answer is sent. */
private const val UNDO_SHOW_MS = 6_000L

/** How long "Skipped · Go back · Wrong" stays after Skip. */
private const val AFTER_SKIP_SHOW_MS = 6_000L

/** Show the card this long before the scene starts. */
private const val ASK_LEAD_MS = 2_000L

/** Ask after the scene only when playback just passed its end (not after a jump far past it). */
private const val AFTER_SCENE_WINDOW_MS = 3_000L
private const val AFTER_SCENE_SHOW_MS = 15_000L

private fun CleanSkip.cardId(): String = ids.firstOrNull() ?: key

/** Called on each progress tick on profiles with the Skip button. */
internal fun PlayerRuntimeController.trackCleanStreamAsk(positionMs: Long, offsetMs: Long) {
    val current = _uiState.value.cleanReview
    // "Skipped · Go back · Wrong" stays for its few seconds whatever plays now
    if (current?.skipped == true) return
    // So does "↩ Undo" after Right or Not a scene
    if (current?.sent != null) return
    val config = com.nuvio.tv.core.cleanstream.CleanStreamSettings.current
    // Validation mode (editors, adults): every scene, whatever "What to skip" says, and disputed ones too
    val validating = config.cleanValidating()
    fun playing(s: CleanSkip) = s.channel != "audio" && s.cardId() !in cleanAskDone && !isCleanSkipDisabled(s) &&
        (validating || com.nuvio.tv.core.cleanstream.CleanStreamRules.asks(s, config.askKinds, config.skipWithButton)) &&
        positionMs >= s.startMs + offsetMs - (if (validating) 0L else ASK_LEAD_MS) && positionMs < s.endMs + offsetMs
    val confirmed = cleanSkips.firstOrNull { playing(it) }
    // Viewers said "Not a scene" about a disputed one: it waits for an editor, adults aren't asked
    // AI scenes found ahead of playback (PlayerRuntimeControllerCleanStreamAiScenes.kt) count as unconfirmed;
    // AI nudity gets the card too in validation mode and on adults' "Ask" (instead of the blur)
    val aiScenes = cleanAiSceneSkips(withNudity = validating || config.cleanNudityAsks(), forActions = true)
    val pending = if (confirmed == null) (cleanPending + aiScenes).firstOrNull { (validating || !it.disputed) && playing(it) } else null
    val active = confirmed ?: pending
    when {
        active != null -> {
            val id = active.cardId()
            if (current == null || current.segmentId != id || !current.ask) {
                _uiState.update {
                    it.copy(cleanReview = CleanStreamReviewPrompt(
                        segmentId = id,
                        label = CleanText.kind(active.category, active.label) + if (active.ai) " · AI" else "",
                        ask = true,
                        endMs = active.endMs + offsetMs,
                        startMs = active.startMs + offsetMs,
                        confirmed = confirmed != null,
                        hidden = validating,
                        validating = validating,
                        hideInstead = active.ai && active.category == "nudity",
                    ))
                }
            }
        }
        current != null && current.ask -> {
            // The scene played to its end (watched, not skipped): only now can the viewer
            // judge it, so ask "Was it right?" for a few seconds
            if (positionMs >= current.endMs && positionMs < current.endMs + AFTER_SCENE_WINDOW_MS) {
                cleanAskDone += current.segmentId
                showCleanStreamAfterScene(current.copy(ask = false, wrongChoice = false, hidden = false))
            } else {
                // Jumped away, or a confirmed scene is over: the card goes away
                cleanAskDone += current.segmentId
                _uiState.update { it.copy(cleanReview = null) }
            }
        }
    }
}

private fun PlayerRuntimeController.showCleanStreamAfterScene(prompt: CleanStreamReviewPrompt) {
    _uiState.update { it.copy(cleanReview = prompt) }
    cleanReviewJob?.cancel()
    cleanReviewJob = launchCleanStream("cleanstream review") {
        delay(AFTER_SCENE_SHOW_MS)
        _uiState.update { if (it.cleanReview?.segmentId == prompt.segmentId && it.cleanReview?.ask == false) it.copy(cleanReview = null) else it }
    }
}

/** The viewer answered on the scene card. */
internal fun PlayerRuntimeController.answerCleanStreamReview(answer: CleanStreamAnswer) {
    val prompt = _uiState.value.cleanReview ?: return
    // The "↩ Undo" card: Undo brings the question back, ✕ or Back sends the answer now
    if (prompt.sent != null) {
        cleanReviewJob?.cancel()
        if (answer == CleanStreamAnswer.UNDO) undoCleanStreamAnswer() else commitPendingCleanStreamAnswer()
        return
    }
    // "Wrong": ask what was wrong, keep the card
    if (answer == CleanStreamAnswer.WRONG) {
        // Keep the question open until answered (also after a skip)
        cleanReviewJob?.cancel()
        _uiState.update { it.copy(cleanReview = prompt.copy(wrongChoice = true)) }
        return
    }
    // "Don't skip": hide the card while the scene plays; it asks "Was it right?" when it ends
    if (answer == CleanStreamAnswer.KEEP) {
        _uiState.update { it.copy(cleanReview = prompt.copy(hidden = true)) }
        return
    }
    cleanReviewJob?.cancel()
    _uiState.update { it.copy(cleanReview = null) }
    cleanAskDone += prompt.segmentId
    // "Hide it" on AI nudity (adults' "Ask"): blur the rest of the scene, no jump
    if (answer == CleanStreamAnswer.SKIP && prompt.hideInstead) {
        cleanAiHideScenes += prompt.startMs to prompt.endMs
        cleanDiag("AI filter: viewer chose to hide ${formatDiagTime(prompt.startMs)}-${formatDiagTime(prompt.endMs)}")
        return
    }
    // "Right" and "Not a scene" wait a few seconds with "↩ Undo" before they are sent
    if (answer == CleanStreamAnswer.CONFIRM || answer == CleanStreamAnswer.NOT_A_SCENE) {
        offerCleanStreamUndo(prompt, answer)
        return
    }
    sendCleanStreamAnswer(prompt, answer)
}

private fun PlayerRuntimeController.offerCleanStreamUndo(prompt: CleanStreamReviewPrompt, answer: CleanStreamAnswer) {
    // "Not a scene" about AI nudity: the picture comes back at once (put back by Undo)
    if (answer == CleanStreamAnswer.NOT_A_SCENE && prompt.hideInstead) {
        cleanAiNotScenes += prompt.startMs to prompt.endMs
        if (_uiState.value.cleanAiBlur) _uiState.update { it.copy(cleanAiBlur = false, cleanAiBlurAsk = false) }
    }
    cleanPendingAnswer = prompt to answer
    _uiState.update { it.copy(cleanReview = prompt.copy(sent = answer, wrongChoice = false, skipped = false, hidden = false)) }
    cleanReviewJob = launchCleanStream("cleanstream review") {
        delay(UNDO_SHOW_MS)
        commitPendingCleanStreamAnswer()
    }
}

/** Send the answer waiting on the "↩ Undo" card now (time is up, ✕, Back, a new title, leaving). */
internal fun PlayerRuntimeController.commitPendingCleanStreamAnswer() {
    val (prompt, answer) = cleanPendingAnswer ?: return
    cleanPendingAnswer = null
    _uiState.update { if (it.cleanReview?.sent != null) it.copy(cleanReview = null) else it }
    sendCleanStreamAnswer(prompt, answer)
}

/** "↩ Undo": nothing is sent and the question comes back. */
private fun PlayerRuntimeController.undoCleanStreamAnswer() {
    val (prompt, answer) = cleanPendingAnswer ?: run {
        _uiState.update { it.copy(cleanReview = null) }
        return
    }
    cleanPendingAnswer = null
    if (answer == CleanStreamAnswer.NOT_A_SCENE && prompt.hideInstead) {
        cleanAiNotScenes -= prompt.startMs to prompt.endMs // the blur returns at its next check
    }
    cleanDiag("Scene card: ${if (answer == CleanStreamAnswer.CONFIRM) "Right" else "Not a scene"} undone (${prompt.label})")
    val question = prompt.copy(sent = null, wrongChoice = false)
    if (!question.ask) showCleanStreamAfterScene(question)
    else {
        cleanAskDone -= prompt.segmentId
        _uiState.update { it.copy(cleanReview = question) }
    }
}

/** Act on a final answer: teach the AI, send the vote or mark, thank the viewer. */
private fun PlayerRuntimeController.sendCleanStreamAnswer(prompt: CleanStreamReviewPrompt, answer: CleanStreamAnswer) {
    // Editors' answers also teach the AI (embeddings only; PlayerRuntimeControllerCleanStreamTeach)
    if (answer == CleanStreamAnswer.CONFIRM || answer == CleanStreamAnswer.NOT_A_SCENE) {
        val scene = (cleanSkips + cleanPending + cleanAiSceneSkips(withNudity = true)).firstOrNull { it.cardId() == prompt.segmentId }
        teachCleanStreamFromCard(scene, right = answer == CleanStreamAnswer.CONFIRM)
    }
    // "Right" about a scene that is already confirmed: nothing to send
    if (answer == CleanStreamAnswer.CONFIRM && prompt.confirmed) {
        showCleanStreamNotice(important = true, text = CleanText.t("Thanks!", "شكراً!"))
        return
    }
    when (answer) {
        CleanStreamAnswer.DISMISS -> return
        CleanStreamAnswer.WRONG_TIME -> {
            // The scene is real but in the wrong place: move this film's timing
            openCleanStreamTiming()
            return
        }
        CleanStreamAnswer.GO_BACK -> {
            // Watch the skipped part after all (the card does not come back for it)
            if (!isPartyControlLocked) {
                seekPlaybackTo((prompt.startMs - 2_000L).coerceAtLeast(0L), androidx.media3.exoplayer.SeekParameters.EXACT, exact = true)
                scheduleProgressSyncAfterSeek()
            }
            return
        }
        else -> Unit
    }

    // Skip (and Right, while the scene plays): jump to the end of the scene
    if (prompt.ask && (answer == CleanStreamAnswer.SKIP || answer == CleanStreamAnswer.CONFIRM) && !isPartyControlLocked) {
        val config = CleanStreamSettings.current
        val scenes = (cleanSkips + cleanPending + cleanAiSceneSkips()).filter { it.channel != "audio" }
        val scene = scenes.firstOrNull { it.cardId() == prompt.segmentId }
        // Past the scene with the safety margin, as on children's profiles, and past any
        // scene that starts where it ends (the card can't ask about it while it shows "Skipped")
        val target = if (scene != null) {
            com.nuvio.tv.core.cleanstream.CleanStreamRules.skipTargetThrough(
                scene = scene,
                candidates = scenes,
                offsetMs = config.offsetMs,
                marginMs = config.marginMs,
                endMarginMs = 300L,
                durationMs = currentPlaybackDurationMs(),
                isDisabled = { isCleanSkipDisabled(it) },
            )
        } else {
            val duration = currentPlaybackDurationMs().takeIf { it > 0 } ?: Long.MAX_VALUE
            (prompt.endMs + config.marginMs + 50).coerceAtMost(duration)
        }
        seekPlaybackTo(target, androidx.media3.exoplayer.SeekParameters.EXACT, exact = true)
        scheduleProgressSyncAfterSeek()
    }
    if (answer == CleanStreamAnswer.SKIP) {
        // For a few seconds: "Skipped · Go back · Wrong", in case it was not the right scene or time
        val after = prompt.copy(skipped = true, wrongChoice = false)
        _uiState.update { it.copy(cleanReview = after) }
        cleanReviewJob = launchCleanStream("cleanstream review") {
            delay(AFTER_SKIP_SHOW_MS)
            _uiState.update { if (it.cleanReview == after) it.copy(cleanReview = null) else it }
        }
        return
    }

    val right = answer == CleanStreamAnswer.CONFIRM
    val contentKey = cleanContentKey ?: return
    val serverUrl = CleanStreamSettings.current.serverUrl
    val all = cleanSkips + cleanPending + cleanAiSceneSkips(withNudity = true)
    val scene = all.firstOrNull { it.cardId() == prompt.segmentId }
    // "Right" about a scene the AI found: send it as this viewer's mark, so it reaches
    // everyone once a second viewer or an editor agrees (like a scene marked with OK)
    if (right && scene != null && scene.ai) {
        val kind = when {
            scene.category == "nudity" -> CleanStreamMarkKind.NUDITY
            scene.severity == "low" -> CleanStreamMarkKind.KISSING
            else -> CleanStreamMarkKind.SEX
        }
        launchCleanStream("cleanstream ai scene mark") {
            val ref = withTimeoutOrNull(15_000L) { cleanStreamLocalTimeline() }
            CleanStreamClient.contribute(
                serverUrl = CleanStreamSettings.current.serverUrl,
                contentId = contentKey,
                startMs = scene.startMs,
                endMs = scene.endMs,
                category = kind.category,
                severity = kind.severity,
                comment = kind.comment.replace("marked on TV", "found by AI, confirmed on TV"),
                ref = ref,
                channel = kind.channel,
                copy = cleanStreamCopy(),
            )
        }
    }
    // "Wrong" about a scene the AI found (this TV's or another TV's): kept out of the hints this TV
    // sends and reported, so an editor's answer removes it for everyone. Until December 2026 a
    // Wrong on this TV's own AI scene only stopped it for this playback, and the scene was still
    // sent and shared (Clayface: the editor's answers never reached the server)
    if (!right && scene != null && scene.ai) {
        val shift = CleanStreamSettings.current.offsetMs
        val start = scene.startMs + shift
        val end = scene.endMs + shift
        cleanAiNotScenes += start to end
        reportCleanStreamSharedAiWrong(start, end)
        reportCleanStreamOwnAiWrong(start, end)
    }
    val ids = scene?.ids.orEmpty()
    // Where it played on this copy, sent with this copy's fingerprint
    val offset = CleanStreamSettings.current.offsetMs
    val placed = scene?.let { (it.startMs + offset) to (it.endMs + offset) }
    if (right) {
        cleanPending = cleanPending.filterNot { it.cardId() == prompt.segmentId }
    } else {
        // Not a scene: stop skipping it in this playback too
        cleanDisabledIds += ids.ifEmpty { listOf(prompt.segmentId) }
    }
    recomputeMergedSkipIntervals()
    if (ids.isNotEmpty()) {
        launchCleanStream("cleanstream review") {
            if (right) {
                val ref = withTimeoutOrNull(15_000L) { cleanStreamLocalTimeline() }
                val copy = cleanStreamCopy()
                ids.forEach { CleanStreamClient.vote(serverUrl, contentKey, it, up = true, ref = ref, placed = placed, copy = copy) }
            } else {
                ids.forEach { CleanStreamClient.vote(serverUrl, contentKey, it, up = false, reason = "not_a_scene") }
            }
        }
    }
    val editor = CleanStreamSettings.current.editorKey.isNotBlank()
    showCleanStreamNotice(
        important = true,
        text = when {
            right && editor -> CleanText.t("Confirmed for everyone ✓", "تم التأكيد للجميع ✓")
            right -> CleanText.t("Thanks, you confirmed this scene", "شكراً، أكدت هذا المشهد")
            editor -> CleanText.t("Removed for everyone. To undo: admin page, Recent decisions", "حُذف للجميع. للتراجع: صفحة الإدارة، القرارات الأخيرة")
            else -> CleanText.t("Thanks, reported as not a scene", "شكراً، تم الإبلاغ أنه ليس مشهداً")
        },
    )
}
