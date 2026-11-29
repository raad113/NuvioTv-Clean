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
): Boolean {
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
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .background(Color.White.copy(alpha = if (focused) 0.22f else 0.06f), shape)
            .border(if (focused) 1.5.dp else 1.dp, if (focused) GlassEdgeFocused else GlassEdge, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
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

/** Glass note while a marked scene waits to be shared: seconds left, and how to cancel. */
@Composable
internal fun CleanStreamShareCountdown(endsAt: Long?, modifier: Modifier = Modifier) {
    if (endsAt == null) return
    var now by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    androidx.compose.runtime.LaunchedEffect(endsAt) {
        while (now < endsAt) {
            kotlinx.coroutines.delay(200)
            now = android.os.SystemClock.elapsedRealtime()
        }
    }
    val seconds = ((endsAt - now + 999) / 1000).coerceAtLeast(0)
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .glassPanel(shape)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.tv.material3.Icon(
            imageVector = androidx.compose.material.icons.Icons.Filled.Shield,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.8f),
            modifier = Modifier.size(18.dp),
        )
        Text(text = "Sharing in $seconds s", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, style = GlassTextStyle)
        Text(text = "Hold OK to cancel", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, style = GlassTextStyle)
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
            text = "Marking  %d:%02d".format(seconds / 60, seconds % 60),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Press OK to end",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 13.sp,
        )
    }
}

/**
 * A small question about an unconfirmed scene, in the bottom-right corner:
 * while it plays "Skip / Confirm / Not a scene / x"; after it played (when not
 * answered) "Yes / Not a scene / x". x and Back close it without answering.
 */
@Composable
internal fun CleanStreamReviewPanel(
    prompt: CleanStreamReviewPrompt,
    onAnswer: (CleanStreamAnswer) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(prompt.segmentId, prompt.ask) { runCatching { firstFocus.requestFocus() } }
    val shape = RoundedCornerShape(14.dp)
    androidx.compose.foundation.layout.Column(
        modifier = modifier
            .widthIn(max = 420.dp)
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
                text = if (prompt.ask) "Unconfirmed: ${prompt.label}" else "Was it right? ${prompt.label}",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = GlassTextStyle,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (prompt.ask) {
                GlassButton("Skip", { onAnswer(CleanStreamAnswer.SKIP) }, Modifier.focusRequester(firstFocus))
                GlassButton("Confirm", { onAnswer(CleanStreamAnswer.CONFIRM) })
            } else {
                GlassButton("Yes", { onAnswer(CleanStreamAnswer.CONFIRM) }, Modifier.focusRequester(firstFocus))
            }
            GlassButton("Not a scene", { onAnswer(CleanStreamAnswer.NOT_A_SCENE) })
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
