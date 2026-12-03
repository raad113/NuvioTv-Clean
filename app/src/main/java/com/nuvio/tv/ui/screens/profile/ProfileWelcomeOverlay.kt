package com.nuvio.tv.ui.screens.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanStreamWelcomeSound
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/*
 * NuvioTv-Clean: the welcome after a correct PIN, a "clean logo reveal" (the owner's
 * pick, December 2026, after a stock logo-reveal video; this is our own version and the
 * sound is original, res/raw/nuvio_clean_welcome_logo.ogg). 3.4 s:
 *   0-0.95 s  on soft white, the profile picture and "Welcome, name" fly in from the
 *             sides, spinning and blurred (blur shows on Android 12+ only)
 *   1.0 s     they snap into place with a small bounce
 *   1.3 s     "Nuvio Clean" fades in under the name
 *   1.6-2.3 s a light flare sweeps across
 *   2.6-3.4 s the welcome fades away and Home appears
 * It replaced the teal "curtain call" (look B1).
 */

private val Ink = Color(0xFF343E4A)
private val TaglineTeal = Color(0xFF289691)
private val PaperCentre = Color(0xFFF7F7F7)
private val PaperEdge = Color(0xFFBCBCBC)

private const val TOTAL_MS = 3_400
private const val ENTER_AT_MS = 2_600L

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun easeOut(x: Float) = 1f - (1f - clamp01(x)).pow(3)

@Composable
internal fun ProfileWelcomeOverlay(
    profile: UserProfile,
    avatarImageUrl: String?,
    onEnter: () -> Unit,
    onFinished: () -> Unit,
) {
    // One clock in seconds; every part of the picture is worked out from it
    val clock = remember { Animatable(0f) }

    // The welcome sound chosen in Settings > Nuvio Clean (new sound by default, chime or off)
    val context = LocalContext.current
    LaunchedEffect(profile.id) {
        CleanStreamWelcomeSound.play(context, CleanStreamSettings.current.welcomeSoundStyle)
    }

    LaunchedEffect(profile.id) {
        launch { clock.animateTo(TOTAL_MS / 1000f, tween(TOTAL_MS, easing = LinearEasing)) }
        // Home starts loading as the welcome fades
        delay(ENTER_AT_MS)
        onEnter()
        // Normally Home has opened by now; if not, give the remote back
        delay(TOTAL_MS - ENTER_AT_MS + 2_000L)
        onFinished()
    }

    // Takes the remote's keys while it plays, so nothing behind it is pressed
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val t = clock.value
    val fly = easeOut(t / 0.95f)
    val bounce = if (t > 0.95f) 1f + 0.05f * sin(PI.toFloat() * clamp01((t - 0.95f) / 0.25f)) else 1f
    val spinDegrees = (1f - fly) * 468f
    val blurDp = 14f * (1f - fly).pow(1.5f)
    val piecesAlpha = clamp01(t / 0.35f)
    val taglineAlpha = clamp01((t - 1.3f) / 0.3f)
    val flare = clamp01((t - 1.6f) / 0.7f)
    val overlayAlpha = clamp01(t / 0.2f) * (1f - clamp01((t - 2.6f) / 0.8f))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent { true }
            .focusable()
            .graphicsLayer { alpha = overlayAlpha }
            .background(Brush.radialGradient(listOf(PaperCentre, PaperCentre, PaperEdge), radius = 1500f)),
        contentAlignment = Alignment.Center,
    ) {
        // The soft shadow on the "floor" under the sign
        Canvas(
            modifier = Modifier
                .offset(y = 92.dp)
                .width(480.dp)
                .height(16.dp)
                .blur(8.dp)
                .graphicsLayer { alpha = piecesAlpha },
        ) {
            drawOval(Color.Black.copy(alpha = 0.22f), size = size)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                ProfileAvatarCircle(
                    name = profile.name,
                    colorHex = profile.avatarColorHex,
                    size = 120.dp,
                    avatarImageUrl = avatarImageUrl,
                    modifier = Modifier
                        .graphicsLayer {
                            translationX = -420.dp.toPx() * (1f - fly)
                            rotationY = spinDegrees
                            scaleX = bounce
                            scaleY = bounce
                            alpha = piecesAlpha
                            cameraDistance = 12f * density
                        }
                        .blur(blurDp.dp),
                )
                Text(
                    text = CleanText.t("Welcome, ${profile.name}", "أهلاً، ${profile.name}"),
                    color = Ink,
                    fontSize = 44.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .graphicsLayer {
                            translationX = 480.dp.toPx() * (1f - fly)
                            rotationY = -spinDegrees * 0.7f
                            scaleX = bounce
                            scaleY = bounce
                            alpha = piecesAlpha
                            cameraDistance = 12f * density
                        }
                        .blur(blurDp.dp),
                )
            }
            Text(
                text = "Nuvio Clean",
                color = TaglineTeal,
                fontSize = 24.sp,
                modifier = Modifier
                    .padding(top = 6.dp, start = 140.dp)
                    .graphicsLayer {
                        alpha = taglineAlpha
                        translationY = 8.dp.toPx() * (1f - taglineAlpha)
                    },
            )
        }

        // The light flare sweeping across the sign
        if (flare > 0f && flare < 1f) {
            val strength = sin(PI.toFloat() * flare)
            Canvas(modifier = Modifier.fillMaxWidth().height(140.dp).offset(y = (-14).dp)) {
                val x = size.width * (0.15f + 0.7f * flare)
                val y = size.height / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.75f * strength), Color.White.copy(alpha = 0f)),
                        center = Offset(x, y),
                        radius = 70.dp.toPx(),
                    ),
                    radius = 70.dp.toPx(),
                    center = Offset(x, y),
                )
                val streak = 260.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.White.copy(alpha = 0f),
                        0.5f to Color.White.copy(alpha = strength),
                        1f to Color.White.copy(alpha = 0f),
                        startX = x - streak,
                        endX = x + streak,
                    ),
                    topLeft = Offset(x - streak, y - 2.dp.toPx()),
                    size = Size(streak * 2, 4.dp.toPx()),
                )
            }
        }
    }
}
