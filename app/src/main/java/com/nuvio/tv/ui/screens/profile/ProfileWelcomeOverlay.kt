package com.nuvio.tv.ui.screens.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.ui.draw.blur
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.sin

/*
 * NuvioTv-Clean: the welcome after a correct PIN. The owner picked "curtain call" in
 * teal (look B1 of the mock-ups, December 2026): teal velvet curtains close over the
 * PIN screen and sweep open; behind them the profile picture and "Welcome, <name>"
 * glow in mint between two rows of blinking marquee bulbs. The sign then zooms towards
 * the viewer, the pelmet lifts away and Home opens like the film starting.
 * As the curtains open, the picture and the name fly in from the sides, spinning and
 * blurred, and snap into place; "Nuvio Clean" and "Made with ♥ by Raad" fade in under
 * the name and a light flare sweeps across (the owner's request, December 2026, taking
 * the motion of the white "logo reveal" tried in build 156). Blur shows on Android 12+.
 */

private val VelvetLight = Color(0xFF0F5F5C)
private val VelvetDark = Color(0xFF0A4644)
private val PelmetLight = Color(0xFF137470)
private val PelmetDark = Color(0xFF0C5552)
private val Mint = Color(0xFF9FF3EE)
private val Stage = Color(0xFF07090C)

private val CurtainEasing = CubicBezierEasing(0.6f, 0f, 0.3f, 1f)
// Fast at first, gently into place (ease-out cubic)
private val FlyEasing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)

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
    // The fly-in (0 = off at the sides, spinning; 1 = in place), the snap's bounce,
    // the two lines under the name and the light flare
    val fly = remember { Animatable(0f) }
    val bounce = remember { Animatable(0f) }
    val tagline = remember { Animatable(0f) }
    val flare = remember { Animatable(0f) }

    // The welcome sound chosen in Settings > Nuvio Clean (Shimmer, Chime or Off).
    // Left to finish as Home opens
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(profile.id) {
        com.nuvio.tv.core.cleanstream.CleanStreamWelcomeSound.play(
            context,
            com.nuvio.tv.core.cleanstream.CleanStreamSettings.current.welcomeSoundStyle,
        )
    }

    LaunchedEffect(profile.id) {
        // The curtains draw shut over the PIN screen
        coroutineScope {
            launch { stageAlpha.animateTo(1f, tween(450)) }
            curtainClose.animateTo(1f, tween(450, easing = CurtainEasing))
        }
        delay(150)
        // ...and sweep open while the picture and the name fly in from the sides
        // (longer at the owner's request: about 7 s in all, so the sign can be read)
        launch { curtainClose.animateTo(0f, tween(1500, easing = CurtainEasing)) }
        coroutineScope {
            launch { signRise.snapTo(0f); signAlpha.animateTo(1f, tween(450)) }
            fly.animateTo(1f, tween(1100, easing = FlyEasing))
        }
        // They snap into place (1.7 s); the lines fade in and the light sweeps across
        coroutineScope {
            launch { bounce.animateTo(1f, tween(300, easing = LinearEasing)) }
            launch { delay(300); tagline.animateTo(1f, tween(400)) }
            launch { delay(600); flare.animateTo(1f, tween(800, easing = LinearEasing)) }
        }
        // Time to read the sign before Home opens (6.1 s)
        delay(3_000)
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

    // Drawn left to right in every language: in Arabic the mirrored layout moved the
    // curtains over the sign (December 2026). The Arabic text itself still reads right to left.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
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
                    // a small bounce as the pieces snap into place
                    val snap = 1f + 0.05f * sin(PI.toFloat() * bounce.value)
                    scaleX = signZoom.value * snap
                    scaleY = signZoom.value * snap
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
                modifier = Modifier
                    .graphicsLayer {
                        translationX = -420.dp.toPx() * (1f - fly.value)
                        rotationY = (1f - fly.value) * 468f
                        cameraDistance = 12f * density
                    }
                    .blur((14f * (1f - fly.value) * (1f - fly.value)).dp)
                    .shadow(24.dp, CircleShape, ambientColor = Mint, spotColor = Mint),
            )
            Text(
                text = CleanText.t("Welcome, ${profile.name}", "أهلاً، ${profile.name}"),
                style = TextStyle(
                    color = Mint,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(color = Mint.copy(alpha = 0.7f), blurRadius = 28f),
                ),
                modifier = Modifier
                    .graphicsLayer {
                        translationX = 480.dp.toPx() * (1f - fly.value)
                        rotationY = -(1f - fly.value) * 330f
                        cameraDistance = 12f * density
                    }
                    .blur((14f * (1f - fly.value) * (1f - fly.value)).dp),
            )
            // "Nuvio Clean" and "Made with ♥ by Raad" (the owner's request)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = tagline.value
                    translationY = 8.dp.toPx() * (1f - tagline.value)
                },
            ) {
                Text(
                    text = "Nuvio Clean",
                    style = TextStyle(color = Mint, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                )
                androidx.compose.material3.Text(
                    text = buildAnnotatedString {
                        append(CleanText.t("Made with ", "صُنع بـ "))
                        withStyle(SpanStyle(color = Color(0xFFFF5A6E))) { append("♥") }
                        append(CleanText.t(" by Raad", " بواسطة رعد"))
                    },
                    style = TextStyle(color = Color(0xFFB9D9D6), fontSize = 16.sp),
                )
            }
            MarqueeBulbs(offset = true)
        }

        // The light flare sweeping across the sign
        if (flare.value > 0f && flare.value < 1f) {
            val strength = sin(PI.toFloat() * flare.value)
            Canvas(modifier = Modifier.align(Alignment.Center).fillMaxWidth().height(160.dp)) {
                val x = size.width * (0.2f + 0.6f * flare.value)
                val y = size.height / 2f
                val glow = 70.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.6f * strength), Color.White.copy(alpha = 0f)),
                        center = Offset(x, y),
                        radius = glow,
                    ),
                    radius = glow,
                    center = Offset(x, y),
                )
                val streak = 260.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.White.copy(alpha = 0f),
                        0.5f to Color.White.copy(alpha = 0.9f * strength),
                        1f to Color.White.copy(alpha = 0f),
                        startX = x - streak,
                        endX = x + streak,
                    ),
                    topLeft = Offset(x - streak, y - 2.dp.toPx()),
                    size = Size(streak * 2, 4.dp.toPx()),
                )
            }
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
    // Read only while drawing (graphicsLayer), so the bulbs don't rebuild every frame
    val blinkState = rememberInfiniteTransition(label = "marquee").animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "marqueeBlink",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(10) { index ->
            val first = (index % 2 == 0) != offset
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .graphicsLayer {
                        val blink = blinkState.value
                        alpha = (if (first) blink else 1.25f - blink).coerceIn(0.2f, 1f)
                    }
                    .shadow(10.dp, CircleShape, ambientColor = Mint, spotColor = Mint)
                    .background(Mint, CircleShape),
            )
        }
    }
}
