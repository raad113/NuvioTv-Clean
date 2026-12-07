package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Shield
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.tv.core.cleanstream.CleanText
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/*
 * NuvioTv-Clean: marking a scene without opening the controls.
 *
 * Every remote (Google TV, Mi Box, TV makers' remotes) has the arrows, OK and
 * Back, and little else in common, so the shortcut is holding OK for about a
 * second while the controls are hidden. A short press still plays or pauses
 * (on release instead of on press, so a hold does not pause first). Remotes
 * and keyboards that have them can also use the red button, Bookmark or S.
 */

/** How long OK must be held to work as the shield. */
private const val CLEAN_OK_HOLD_MS = 800L

/** Whether OK is held, and whether the hold already worked as the shield. */
internal class CleanOkHold {
    var held = false
    var fired = false
}

/**
 * Handle the shield shortcut. Returns true when the key was used.
 * Called only when no panel or dialog is open.
 */
internal fun cleanStreamShieldKey(
    event: KeyEvent,
    uiState: PlayerUiState,
    hold: CleanOkHold,
    viewModel: PlayerViewModel,
    /** Moves the focus to the scene card; true when there is one to focus. */
    onFocusCard: () -> Boolean = { false },
): Boolean {
    // Down on the bare video, while a scene card shows: go to the card's buttons
    if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !uiState.showControls && uiState.cleanReview?.hidden == false) {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) return onFocusCard()
        return event.action == KeyEvent.ACTION_UP
    }
    when (event.keyCode) {
        KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_BOOKMARK, KeyEvent.KEYCODE_S -> {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) viewModel.onCleanStreamMark()
            return true
        }
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Unit
        else -> return false
    }
    when (event.action) {
        KeyEvent.ACTION_DOWN -> {
            if (event.repeatCount == 0) {
                // Only on the bare video; with the controls or the pause screen up, OK works as usual
                if (uiState.showControls || uiState.showPauseOverlay) return false
                hold.held = true
                hold.fired = false
                return true
            }
            if (!hold.held) return false
            if (!hold.fired && event.eventTime - event.downTime >= CLEAN_OK_HOLD_MS) {
                hold.fired = true
                viewModel.onCleanStreamMark()
            }
            return true
        }
        KeyEvent.ACTION_UP -> {
            if (!hold.held) return false
            hold.held = false
            if (!hold.fired) {
                // While a scene is being marked, a short press marks its end;
                // otherwise a short press plays or pauses, as before
                if (uiState.cleanStreamMarking) viewModel.onCleanStreamMark()
                else viewModel.onEvent(PlayerEvent.OnPlayPause)
            }
            return true
        }
    }
    return false
}

/* ------------------------------------------------------------------ */
/* Glass style: translucent layers, a light edge, a glow when focused   */
/* ------------------------------------------------------------------ */

/** A soft shadow under text on clear glass, so it stays readable over bright pictures. */
internal val GlassTextStyle = androidx.compose.ui.text.TextStyle(
    shadow = androidx.compose.ui.graphics.Shadow(
        color = Color.Black.copy(alpha = 0.7f),
        offset = androidx.compose.ui.geometry.Offset(0f, 1.5f),
        blurRadius = 6f,
    )
)

private val GlassEdge = Color.White.copy(alpha = 0.28f)
private val GlassEdgeFocused = Color.White.copy(alpha = 0.75f)
private val Mint = Color(0xFF3EE0A8)
private val MarkingRed = Color(0xFFE53935)

/** A dark glass card for panels over the video. */
private fun Modifier.glassPanel(shape: androidx.compose.ui.graphics.Shape): Modifier = this
    .background(
        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x59202630), Color(0x40101418))),
        shape,
    )
    .border(1.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.06f))), shape)

private const val GLASS_BUTTON_ARM_MS = 1_000L

/**
 * A small pill-shaped glass button: almost clear, a thin light edge, and only a
 * little brighter (no colour) when focused, so it never distracts from the film.
 */
@Composable
private fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // A new button ignores OK for its first second: a press meant for the card that was
    // there before (or a quick double press) must not answer the new question
    var armed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(GLASS_BUTTON_ARM_MS)
        armed = true
    }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .graphicsLayer { alpha = if (armed) 1f else 0.55f }
            .background(Color.White.copy(alpha = if (focused) 0.22f else 0.06f), shape)
            .border(if (focused) 1.5.dp else 1.dp, if (focused) GlassEdgeFocused else GlassEdge, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = { if (armed) onClick() },
            )
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = if (focused) 1f else 0.85f),
            fontSize = 12.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            style = GlassTextStyle,
        )
    }
}

/**
 * After a scene was marked: "What was it?" with the kinds and Cancel. Kissing
 * is sent if nothing is chosen before the countdown ends. Takes the focus,
 * since the viewer has just pressed OK.
 */
@Composable
internal fun CleanStreamMarkChoicePanel(
    endsAt: Long?,
    onChoose: (CleanStreamMarkKind?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (endsAt == null) return
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    val firstFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(endsAt) {
        runCatching { firstFocus.requestFocus() }
        while (now < endsAt) {
            kotlinx.coroutines.delay(250)
            now = android.os.SystemClock.elapsedRealtime()
        }
    }
    val seconds = ((endsAt - now + 999) / 1000).coerceAtLeast(0)
    val shape = RoundedCornerShape(14.dp)
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .widthIn(max = 520.dp)
            .glassPanel(shape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .closeOnBack { onChoose(null) },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = CleanText.t("What was it?  (sent as Kissing in $seconds s)", "ما نوع المشهد؟  (يرسل كتقبيل خلال $seconds ث)"),
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = GlassTextStyle,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton(CleanText.t("Kissing", "تقبيل"), { onChoose(CleanStreamMarkKind.KISSING) }, Modifier.focusRequester(firstFocus))
            GlassButton(CleanText.t("Nudity", "عري"), { onChoose(CleanStreamMarkKind.NUDITY) })
            GlassButton(CleanText.t("Sex", "جنس"), { onChoose(CleanStreamMarkKind.SEX) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton(CleanText.t("Violence", "عنف"), { onChoose(CleanStreamMarkKind.VIOLENCE) })
            GlassButton(CleanText.t("Language", "ألفاظ"), { onChoose(CleanStreamMarkKind.LANGUAGE) })
            GlassButton(CleanText.t("Cancel", "إلغاء"), { onChoose(null) })
        }
    }
}

/** "Resumed from 12:34" with Continue (selected) and Start over. */
@Composable
internal fun CleanStreamResumePanel(
    positionMs: Long?,
    onAnswer: (startOver: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        runCatching { firstFocus.requestFocus() }
    }
    val shape = RoundedCornerShape(14.dp)
    val time = positionMs?.let { ms ->
        val s = ms / 1000
        if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .widthIn(max = 420.dp)
            .glassPanel(shape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .closeOnBack { onAnswer(false) },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = if (time != null) CleanText.t("Resumed from $time", "استئناف من $time") else CleanText.t("Resumed where you left off", "استئناف من حيث توقفت"),
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = GlassTextStyle,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton(CleanText.t("▶ Continue", "▶ متابعة"), { onAnswer(false) }, Modifier.focusRequester(firstFocus))
            GlassButton(CleanText.t("⟲ Start over", "⟲ من البداية"), { onAnswer(true) })
        }
    }
}

/** Editors: the AI saw a possible scene. "✂ Mark it" starts marking from where it saw it. */
@Composable
internal fun CleanStreamAiCardPanel(
    kind: String,
    onAnswer: (CleanStreamAiAnswer) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        runCatching { firstFocus.requestFocus() }
    }
    val shape = RoundedCornerShape(14.dp)
    val what = when (kind) {
        "sex" -> CleanText.t("a sex scene", "مشهد جنسي")
        "nudity" -> CleanText.t("nudity", "عُري")
        else -> CleanText.t("kissing", "قُبلة")
    }
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .glassPanel(shape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .closeOnBack { onAnswer(CleanStreamAiAnswer.CLOSE) },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = CleanText.t("AI: possible $what", "الذكاء الاصطناعي: ربما $what"),
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = GlassTextStyle,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton(CleanText.t("✂ Mark it", "✂ حدّده"), { onAnswer(CleanStreamAiAnswer.MARK) }, Modifier.focusRequester(firstFocus))
            GlassButton(CleanText.t("✗ Not a scene", "✗ ليس مشهداً"), { onAnswer(CleanStreamAiAnswer.NOT_A_SCENE) })
            GlassButton("✕", { onAnswer(CleanStreamAiAnswer.CLOSE) })
        }
    }
}

/** Adults: the AI blurred the picture. "✗ Not a scene" brings it back (and teaches the AI). */
@Composable
internal fun CleanStreamBlurCardPanel(
    onAnswer: (notNudity: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        runCatching { firstFocus.requestFocus() }
    }
    val shape = RoundedCornerShape(14.dp)
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .glassPanel(shape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .closeOnBack { onAnswer(false) },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = CleanText.t("Hidden by AI. Wrong?", "أخفاه الذكاء الاصطناعي. خطأ؟"),
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = GlassTextStyle,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton(CleanText.t("✗ Not a scene", "✗ ليس مشهداً"), { onAnswer(true) }, Modifier.focusRequester(firstFocus))
            GlassButton("✕", { onAnswer(false) })
        }
    }
}

/** Editors, at 90 % of a film still being marked: "Finished marking this film?" */
@Composable
internal fun CleanStreamFinishPanel(
    /** true = done, false = still working, null = closed with Back (no answer). */
    onAnswer: (done: Boolean?) -> Unit,
    modifier: Modifier = Modifier,
    /** Playing an episode: the question is about the whole show. */
    forShow: Boolean = false,
) {
    val firstFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(50)
        runCatching { firstFocus.requestFocus() }
    }
    val shape = RoundedCornerShape(14.dp)
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .widthIn(max = 420.dp)
            .glassPanel(shape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .closeOnBack { onAnswer(null) },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = if (forShow) CleanText.t("Finished marking the whole show?", "هل انتهيت من تحديد المسلسل كله؟")
            else CleanText.t("Finished marking this film?", "هل انتهيت من تحديد هذا الفيلم؟"),
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = GlassTextStyle,
        )
        Text(
            text = CleanText.t("Done shows it in the Nuvio Clean rows.", "\"تم\" يظهره في قوائم نوفيو كلين."),
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 11.sp,
            maxLines = 2,
            style = GlassTextStyle,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GlassButton(CleanText.t("✓ Done", "✓ تم"), { onAnswer(true) }, Modifier.focusRequester(firstFocus))
            GlassButton(if (forShow) CleanText.t("✎ Not yet", "✎ ليس بعد") else CleanText.t("✎ Still working", "✎ ما زلت أعمل"), { onAnswer(false) })
        }
    }
}

/** Red glass "Marking" tag with the scene's length so far, shown until the end is marked. */
@Composable
internal fun CleanStreamMarkingTag(
    startMs: Long?,
    timeline: kotlinx.coroutines.flow.StateFlow<PlaybackTimelineState>,
    modifier: Modifier = Modifier,
) {
    if (startMs == null) return
    // Read here, so only the tag redraws as playback moves
    val positionMs = timeline.collectAsState().value.currentPosition
    val seconds = ((positionMs - startMs).coerceAtLeast(0L) / 1000L)
    val shape = RoundedCornerShape(50)
    // The dot pulses gently, like a recording light
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "marking").animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable<Float>(
            androidx.compose.animation.core.tween<Float>(800),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "markingDot",
    )
    Row(
        modifier = modifier
            .shadow(16.dp, shape, ambientColor = MarkingRed, spotColor = MarkingRed)
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(MarkingRed.copy(alpha = 0.80f), Color(0xB3801010))),
                shape,
            )
            .border(1.dp, Color.White.copy(alpha = 0.35f), shape)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.size(10.dp).graphicsLayer { alpha = pulse }.background(Color.White, CircleShape))
        Text(
            text = CleanText.t("Marking", "جاري التحديد") + "  %d:%02d".format(seconds / 60, seconds % 60),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = CleanText.t("Press OK to end", "اضغط OK للإنهاء"),
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 13.sp,
        )
    }
}

/**
 * Validation mode (editors, adults' profiles): a small amber tag that stays in the corner, and,
 * while a scene plays, what it is ("Scene: Nudity · AI", "Scene: Kissing · marked"). It never
 * takes the focus.
 */
@Composable
internal fun CleanStreamValidationTag(scene: String?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    val amber = Color(0xFFFFB300)
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .background(Color(0xB3000000), shape)
            .border(1.dp, amber.copy(alpha = 0.7f), shape)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = CleanText.t("Validation mode", "وضع التحقق"),
            color = amber,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        if (scene != null) {
            Text(
                text = CleanText.t("Scene: ", "مشهد: ") + scene,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/**
 * The scene card, in the bottom-right corner. Its first button ([focusRequester])
 * is selected as soon as it shows; x and Back close it without answering.
 */
@Composable
internal fun CleanStreamReviewPanel(
    prompt: CleanStreamReviewPrompt,
    onAnswer: (CleanStreamAnswer) -> Unit,
    focusRequester: androidx.compose.ui.focus.FocusRequester,
    modifier: Modifier = Modifier,
) {
    // After "Wrong", the focus moves to the new first button
    // Selected as soon as it shows (and again when its buttons change), so left and
    // right move between its buttons instead of seeking; Back gives the remote back
    androidx.compose.runtime.LaunchedEffect(prompt.segmentId, prompt.ask, prompt.wrongChoice, prompt.skipped, prompt.sent) {
        kotlinx.coroutines.delay(50) // let the buttons appear first
        runCatching { focusRequester.requestFocus() }
    }
    val shape = RoundedCornerShape(14.dp)
    val state = when {
        prompt.sent == CleanStreamAnswer.CONFIRM -> CleanText.t("you said Right", "قلت صحيح")
        prompt.sent != null -> CleanText.t("you said Not a scene", "قلت ليس مشهداً")
        prompt.wrongChoice -> CleanText.t("What is wrong?", "ما الخطأ؟")
        prompt.skipped -> CleanText.t("skipped", "تم التخطي")
        !prompt.ask -> CleanText.t("Was it right?", "هل كان صحيحاً؟")
        prompt.confirmed -> CleanText.t("confirmed", "مؤكد")
        else -> CleanText.t("unconfirmed", "غير مؤكد")
    }
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .widthIn(max = 460.dp)
            .glassPanel(shape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .closeOnBack { onAnswer(CleanStreamAnswer.DISMISS) },
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            androidx.tv.material3.Icon(
                imageVector = androidx.compose.material.icons.Icons.Filled.Shield,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = "${prompt.label} · $state",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = GlassTextStyle,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val first = Modifier.focusRequester(focusRequester)
            when {
                prompt.sent != null -> {
                    // Sent in a few seconds; Undo brings the question back
                    GlassButton(CleanText.t("↩ Undo", "↩ تراجع"), { onAnswer(CleanStreamAnswer.UNDO) }, first)
                }
                prompt.wrongChoice -> {
                    GlassButton(CleanText.t("Not a scene", "ليس مشهداً"), { onAnswer(CleanStreamAnswer.NOT_A_SCENE) }, first)
                    GlassButton(CleanText.t("Wrong time", "توقيت خاطئ"), { onAnswer(CleanStreamAnswer.WRONG_TIME) })
                }
                prompt.skipped -> {
                    GlassButton(CleanText.t("↩ Go back", "↩ رجوع للمشهد"), { onAnswer(CleanStreamAnswer.GO_BACK) }, first)
                    GlassButton(CleanText.t("✗ Wrong", "✗ خطأ"), { onAnswer(CleanStreamAnswer.WRONG) })
                }
                !prompt.ask -> {
                    GlassButton(CleanText.t("✓ Right", "✓ صحيح"), { onAnswer(CleanStreamAnswer.CONFIRM) }, first)
                    GlassButton(CleanText.t("✗ Wrong", "✗ خطأ"), { onAnswer(CleanStreamAnswer.WRONG) })
                }
                prompt.hideInstead -> {
                    // AI nudity on an adult's "Ask": the picture stays unless they hide it
                    GlassButton(CleanText.t("Hide it", "إخفاؤه"), { onAnswer(CleanStreamAnswer.SKIP) }, first)
                    GlassButton(CleanText.t("Not a scene", "ليس مشهداً"), { onAnswer(CleanStreamAnswer.NOT_A_SCENE) })
                }
                else -> {
                    // While it plays the viewer has not seen it yet: only skip it or not
                    GlassButton(CleanText.t("Skip", "تخطي"), { onAnswer(CleanStreamAnswer.SKIP) }, first)
                    GlassButton(CleanText.t("Don't skip", "لا تتخطَّ"), { onAnswer(CleanStreamAnswer.KEEP) })
                }
            }
            // Always a way to just close the card (the scene then plays, nothing is sent)
            GlassButton("✕", { onAnswer(CleanStreamAnswer.DISMISS) })
        }
    }
}

/** Back (and Escape) closes without answering. */
private fun Modifier.closeOnBack(onBack: () -> Unit): Modifier =
    this.then(Modifier.onKeyEvent { e ->
        val code = e.nativeKeyEvent.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (e.nativeKeyEvent.action == KeyEvent.ACTION_UP) onBack()
            true
        } else false
    })
