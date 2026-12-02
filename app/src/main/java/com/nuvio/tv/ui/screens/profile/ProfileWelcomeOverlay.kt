package com.nuvio.tv.ui.screens.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * NuvioTv-Clean: the welcome after a correct PIN. The owner picked "curtain call" in
 * teal (look B1 of the mock-ups, December 2026): teal velvet curtains close over the
 * PIN screen and sweep open; behind them the profile picture and "Welcome, <name>"
 * glow in mint between two rows of blinking marquee bulbs. The sign then zooms towards
 * the viewer, the pelmet lifts away and Home opens like the film starting.
 */

private val VelvetLight = Color(0xFF0F5F5C)
private val VelvetDark = Color(0xFF0A4644)
private val PelmetLight = Color(0xFF137470)
private val PelmetDark = Color(0xFF0C5552)
private val Mint = Color(0xFF9FF3EE)
private val Stage = Color(0xFF07090C)

private val CurtainEasing = CubicBezierEasing(0.6f, 0f, 0.3f, 1f)

@Composable
internal fun ProfileWelcomeOverlay(
    profile: UserProfile,
    avatarImageUrl: String?,
    onEnter: () -> Unit,
    onFinished: () -> Unit,
) {
    // 0 = curtains open at the sides (off screen), 1 = closed in the middle
    val curtainClose = remember { Animatable(0f) }
    val stageAlpha = remember { Animatable(0f) }
    val signAlpha = remember { Animatable(0f) }
    val signRise = remember { Animatable(24f) }
    val signZoom = remember { Animatable(1f) }
    val pelmetLift = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }

    // The welcome sound (original, res/raw/nuvio_clean_welcome.ogg, made for Nuvio Clean):
    // a soft whoosh as the curtains close, a rising chime as they open, a warm chord under
    // the name and a sparkle on the zoom. Played at a gentle volume; Settings can turn it off
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(profile.id) {
        val player = if (com.nuvio.tv.core.cleanstream.CleanStreamSettings.current.welcomeSound) {
            runCatching {
                android.media.MediaPlayer.create(context, com.nuvio.tv.R.raw.nuvio_clean_welcome)?.apply {
                    setVolume(0.7f, 0.7f)
                    setOnCompletionListener { it.release() }
                    start()
                }
            }.getOrNull()
        } else null
        // Left to finish as Home opens (the sparkle ends with the zoom); it frees itself when done
        onDispose { player?.let { } }
    }

    LaunchedEffect(profile.id) {
        // The curtains draw shut over the PIN screen
        coroutineScope {
            launch { stageAlpha.animateTo(1f, tween(450)) }
            curtainClose.animateTo(1f, tween(450, easing = CurtainEasing))
        }
        delay(150)
        // ...and sweep open on the sign
        coroutineScope {
            launch { curtainClose.animateTo(0f, tween(1100, easing = CurtainEasing)) }
            launch {
                delay(450)
                launch { signAlpha.animateTo(1f, tween(500)) }
                signRise.animateTo(0f, tween(550, easing = FastOutSlowInEasing))
            }
        }
        delay(700)
        // Home starts loading while the sign zooms in and the pelmet lifts
        onEnter()
        coroutineScope {
            launch { signZoom.animateTo(1.9f, tween(700, easing = FastOutSlowInEasing)) }
            launch { delay(150); signAlpha.animateTo(0f, tween(550)) }
            launch { pelmetLift.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
            launch { delay(250); exitAlpha.animateTo(0f, tween(500)) }
        }
        // Normally Home has opened by now; if not, give the remote back
        delay(2_000)
        onFinished()
    }

    // Takes the remote's keys while it plays, so nothing behind it is pressed
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent { true }
            .focusable()
            .alpha(exitAlpha.value),
    ) {
        val screenW = maxWidth
        // The stage behind the curtains
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(stageAlpha.value)
                .background(Brush.radialGradient(listOf(Color(0xFF16302F), Stage), radius = 1400f)),
        )

        // The marquee sign: bulbs, picture, name, bulbs
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    alpha = signAlpha.value
                    translationY = signRise.value * density
                    scaleX = signZoom.value
                    scaleY = signZoom.value
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            MarqueeBulbs(offset = false)
            ProfileAvatarCircle(
                name = profile.name,
                colorHex = profile.avatarColorHex,
                size = 120.dp,
                avatarImageUrl = avatarImageUrl,
                modifier = Modifier.shadow(24.dp, CircleShape, ambientColor = Mint, spotColor = Mint),
            )
            Text(
                text = CleanText.t("Welcome, ${profile.name}", "أهلاً، ${profile.name}"),
                style = TextStyle(
                    color = Mint,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(color = Mint.copy(alpha = 0.7f), blurRadius = 28f),
                ),
            )
            MarqueeBulbs(offset = true)
        }

        // The two curtains, gathered at the sides when open
        val open = 1f - curtainClose.value
        Curtain(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(screenW / 2 + 2.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    translationX = -size.width * 0.75f * open
                    scaleX = 1f - 0.4f * open
                },
        )
        Curtain(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(screenW / 2 + 2.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(1f, 0.5f)
                    translationX = size.width * 0.75f * open
                    scaleX = 1f - 0.4f * open
                },
        )

        // The pelmet across the top, with a mint trim; it lifts away at the end
        Canvas(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(64.dp)
                .graphicsLayer {
                    alpha = stageAlpha.value
                    translationY = -size.height * 1.2f * pelmetLift.value
                },
        ) {
            val band = size.width / 24f
            var x = 0f
            var light = true
            while (x < size.width) {
                drawRect(if (light) PelmetLight else PelmetDark, Offset(x, 0f), Size(band, size.height))
                x += band
                light = !light
            }
            val trim = 5.dp.toPx()
            drawRect(Mint, Offset(0f, size.height - trim), Size(size.width, trim))
        }
    }
}

/** One velvet curtain: soft vertical folds, darker towards the floor. */
@Composable
private fun Curtain(modifier: Modifier) {
    Canvas(modifier = modifier) {
        val fold = size.width / 9f
        var x = 0f
        while (x < size.width) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to VelvetDark, 0.5f to VelvetLight, 1f to VelvetDark,
                    startX = x, endX = x + fold,
                ),
                topLeft = Offset(x, 0f),
                size = Size(fold, size.height),
            )
            x += fold
        }
        // Shadow at the bottom of the folds
        drawRect(
            brush = Brush.verticalGradient(0.65f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f)),
            size = size,
        )
    }
}

/** A row of marquee bulbs blinking in turn. */
@Composable
private fun MarqueeBulbs(offset: Boolean) {
    val blink by rememberInfiniteTransition(label = "marquee").animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "marqueeBlink",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(10) { index ->
            val on = if ((index % 2 == 0) != offset) blink else 1.25f - blink
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .alpha(on.coerceIn(0.2f, 1f))
                    .shadow(10.dp, CircleShape, ambientColor = Mint, spotColor = Mint)
                    .background(Mint, CircleShape),
            )
        }
    }
}
