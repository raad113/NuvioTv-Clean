package com.nuvio.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanStreamWelcomeSound
import com.nuvio.tv.core.cleanstream.CleanText
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * NuvioTv-Clean: the opening animation, each time the app comes to the screen (the owner's
 * choice, December 2026: like the big streaming apps, with our own logo, colours and sound;
 * it replaced the curtain welcome after choosing a profile). When it plays is decided by
 * CleanStreamOpening; MainActivity draws it over everything and any button skips it.
 *
 *   0.00-0.45 s  the dark navy and teal glow fades up
 *   0.20-1.05 s  the play mark's outline traces round in light
 *   1.00-1.45 s  it fills (green to teal), the play arrow pops in, a soft flash
 *   1.25-1.90 s  "nuvio" and "clean" rise under it
 *   1.80-2.50 s  a light flare sweeps across
 *   1.90-2.30 s  "Made with ♥ by Raad" fades in at the bottom
 *   2.75-3.45 s  everything zooms towards the viewer and fades: the app is underneath
 *
 * Everything is read in the drawing phase (graphicsLayer, Canvas), so the 3.45 s never
 * recompose: smooth on small TV boxes.
 */

private const val TOTAL_MS = 3450f

private val Night = Color(0xFF0A111B)
private val Navy = Color(0xFF121A28)
private val Teal = Color(0xFF248795)
private val Mint = Color(0xFF7BF1CC)
private val MarkGreen = Color(0xFF3FE08A)
private val MarkTeal = Color(0xFF2BB5B8)
private val MarkBlue = Color(0xFF2A8FD0)
private val MarkMiddle = Color(0xFF0F2230)

private val SoftOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val SoftInOut = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
private val ZoomIn = CubicBezierEasing(0.55f, 0f, 0.9f, 0.4f)

/** 0..1 for [ms] between [from] and [to], eased. */
private fun phase(ms: Float, from: Float, to: Float, easing: CubicBezierEasing = SoftOut): Float {
    val p = ((ms - from) / (to - from)).coerceIn(0f, 1f)
    return easing.transform(p)
}

/** A little overshoot past 1 before settling (for things that pop into place). */
private fun pop(p: Float): Float = if (p <= 0f) 0f else 1f + sin(p * PI.toFloat()) * 0.12f * (1f - p)

@Composable
fun CleanStreamOpeningIntro(onFinished: () -> Unit) {
    val context = LocalContext.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        CleanStreamWelcomeSound.play(context, CleanStreamSettings.current.welcomeSoundStyle)
        progress.animateTo(1f, tween(TOTAL_MS.toInt(), easing = LinearEasing))
        onFinished()
    }
    val ms = { progress.value * TOTAL_MS }
    val credit = CleanText.t("Made with ♥ by Raad", "صُنع بـ ♥ بواسطة رعد")

    // The logo reads the same in Arabic: always laid out left to right
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 1f - phase(ms(), 2750f, 3450f, SoftInOut) },
        ) {
            val markSize = maxHeight * 0.26f

            // The stage: night blue with a teal glow rising from the bottom, as on the banner
            Canvas(Modifier.fillMaxSize()) {
                val t = ms()
                val bg = phase(t, 0f, 450f)
                drawRect(Night)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Teal.copy(alpha = 0.55f * bg), Navy.copy(alpha = 0f)),
                        center = Offset(size.width / 2f, size.height * 1.15f),
                        radius = size.height * 1.1f,
                    ),
                )
                // A soft glow behind the logo, stronger once it fills, and the flash as it does
                val fill = phase(t, 1000f, 1300f)
                val flash = if (t < 1050f) 0f else (1f - phase(t, 1050f, 1600f)) * 0.35f
                val glowCenter = Offset(size.width / 2f, size.height / 2f - markSize.toPx() * 0.45f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(MarkTeal.copy(alpha = 0.10f * bg + 0.18f * fill), Color.Transparent),
                        center = glowCenter,
                        radius = markSize.toPx() * 1.6f,
                    ),
                    radius = markSize.toPx() * 1.6f,
                    center = glowCenter,
                )
                if (flash > 0f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = flash), Color.Transparent),
                            center = glowCenter,
                            radius = markSize.toPx() * 1.2f,
                        ),
                        radius = markSize.toPx() * 1.2f,
                        center = glowCenter,
                    )
                }
            }

            // The logo and the name, zooming towards the viewer at the end
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val zoom = 1f + 0.7f * phase(ms(), 2750f, 3450f, ZoomIn)
                        scaleX = zoom
                        scaleY = zoom
                        transformOrigin = TransformOrigin.Center
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(Modifier.size(markSize)) { drawMark(ms()) }
                Spacer(Modifier.height(markSize * 0.12f))
                Text(
                    text = "nuvio",
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 64.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                    ),
                    modifier = Modifier.graphicsLayer {
                        val p = phase(ms(), 1250f, 1750f)
                        alpha = p
                        translationY = (1f - p) * 28.dp.toPx()
                    },
                )
                Text(
                    text = "clean",
                    style = TextStyle(
                        color = Mint,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 8.sp,
                    ),
                    modifier = Modifier.graphicsLayer {
                        val p = phase(ms(), 1400f, 1900f)
                        alpha = p
                        translationY = (1f - p) * 22.dp.toPx()
                        // The letters close up as they settle
                        scaleX = 1.12f - 0.12f * p
                    },
                )
            }

            // The light flare sweeping across the logo and the name
            Canvas(Modifier.fillMaxSize()) {
                val f = ((ms() - 1800f) / 700f)
                if (f <= 0f || f >= 1f) return@Canvas
                val strength = sin(f * PI.toFloat())
                val x = size.width * (0.30f + 0.40f * SoftInOut.transform(f))
                val y = size.height / 2f - markSize.toPx() * 0.45f
                // A long thin streak, as a film lens draws it
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.35f * strength), Color.Transparent),
                        startX = x - size.width * 0.35f,
                        endX = x + size.width * 0.35f,
                    ),
                    topLeft = Offset(x - size.width * 0.35f, y - 1.5.dp.toPx()),
                    size = Size(size.width * 0.70f, 3.dp.toPx()),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = 0.55f * strength), Mint.copy(alpha = 0.15f * strength), Color.Transparent),
                        center = Offset(x, y),
                        radius = 60.dp.toPx(),
                    ),
                    radius = 60.dp.toPx(),
                    center = Offset(x, y),
                )
            }

            Text(
                text = credit,
                style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, letterSpacing = 1.sp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 40.dp)
                    .graphicsLayer { alpha = phase(ms(), 1900f, 2300f) },
            )
        }
    }
}

/** The play mark of the launcher icon: a rounded triangle, a dark middle and a white arrow. */
private fun DrawScope.drawMark(t: Float) {
    val s = size.minDimension
    val outer = roundedTriangle(
        Offset(0.14f * s, 0.08f * s), Offset(0.92f * s, 0.50f * s), Offset(0.14f * s, 0.92f * s),
        0.16f * s,
    )
    val brush = Brush.linearGradient(
        colors = listOf(MarkGreen, MarkTeal, MarkBlue),
        start = Offset(0f, 0f),
        end = Offset(s, s),
    )
    val trace = phase(t, 200f, 1050f, SoftInOut)
    val fill = phase(t, 1000f, 1300f)

    // 1. The outline traces round in light, with a bright head
    if (trace > 0f && fill < 1f) {
        val measure = PathMeasure()
        measure.setPath(outer, true)
        val drawn = Path()
        measure.getSegment(0f, measure.length * trace, drawn, true)
        val lineAlpha = 1f - fill
        for ((width, a) in listOf(0.10f to 0.10f, 0.06f to 0.20f, 0.025f to 1f)) {
            drawPath(
                path = drawn,
                brush = brush,
                alpha = a * lineAlpha,
                style = Stroke(width = width * s, cap = StrokeCap.Round),
            )
        }
        if (trace < 1f) {
            val head = measure.getPosition(measure.length * trace)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.9f * lineAlpha), Color.Transparent),
                    center = head,
                    radius = 0.09f * s,
                ),
                radius = 0.09f * s,
                center = head,
            )
        }
    }

    // 2. It fills, the dark middle and the white arrow pop into place
    if (fill > 0f) {
        val centre = Offset(0.40f * s, 0.50f * s)
        val grow = 0.92f + 0.08f * pop(fill)
        withTransform({ scale(grow, grow, centre) }) {
            drawPath(outer, brush = brush, alpha = fill)
            val middle = roundedTriangle(
                scaled(Offset(0.14f * s, 0.08f * s), centre, 0.50f),
                scaled(Offset(0.92f * s, 0.50f * s), centre, 0.50f),
                scaled(Offset(0.14f * s, 0.92f * s), centre, 0.50f),
                0.08f * s,
            )
            drawPath(middle, color = MarkMiddle, alpha = fill)
            val arrow = pop(phase(t, 1100f, 1450f))
            if (arrow > 0f) {
                val c = Offset(centre.x + 0.02f * s, centre.y)
                val play = roundedTriangle(
                    scaled(Offset(0.14f * s, 0.08f * s), c, 0.22f * arrow),
                    scaled(Offset(0.92f * s, 0.50f * s), c, 0.22f * arrow),
                    scaled(Offset(0.14f * s, 0.92f * s), c, 0.22f * arrow),
                    0.02f * s * arrow,
                )
                drawPath(play, color = Color.White, alpha = phase(t, 1100f, 1250f))
            }
        }
    }
}

private fun scaled(p: Offset, centre: Offset, k: Float): Offset = centre + (p - centre) * k

/** A triangle through [a], [b], [c] with corners rounded by about [r]. */
private fun roundedTriangle(a: Offset, b: Offset, c: Offset, r: Float): Path {
    val pts = listOf(a, b, c)
    val path = Path()
    for (i in 0..2) {
        val v = pts[i]
        val prev = pts[(i + 2) % 3]
        val next = pts[(i + 1) % 3]
        val p1 = v + unit(prev - v) * r
        val p2 = v + unit(next - v) * r
        if (i == 0) path.moveTo(p1.x, p1.y) else path.lineTo(p1.x, p1.y)
        path.quadraticTo(v.x, v.y, p2.x, p2.y)
    }
    path.close()
    return path
}

private fun unit(o: Offset): Offset {
    val d = sqrt(o.x * o.x + o.y * o.y)
    return if (d == 0f) Offset.Zero else Offset(o.x / d, o.y / d)
}
