package com.nuvio.tv.ui.screens.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * NuvioTv-Clean: the welcome after a correct PIN (the owner's request). The screen darkens,
 * the profile's picture springs in with two rings spreading out from it and
 * "Welcome, <name>" rises under it; then everything zooms towards the viewer and fades
 * while the app opens. [onEnter] is called partway through, so Home is already loading.
 */
@Composable
internal fun ProfileWelcomeOverlay(
    profile: UserProfile,
    avatarImageUrl: String?,
    onEnter: () -> Unit,
    onFinished: () -> Unit,
) {
    val veil = remember { Animatable(0f) }
    val avatarScale = remember { Animatable(0.3f) }
    val avatarAlpha = remember { Animatable(0f) }
    val ring1 = remember { Animatable(0f) }
    val ring2 = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val textRise = remember { Animatable(24f) }
    val zoom = remember { Animatable(1f) }
    val exitAlpha = remember { Animatable(1f) }

    LaunchedEffect(profile.id) {
        coroutineScope {
            launch { veil.animateTo(1f, tween(350)) }
            launch { avatarAlpha.animateTo(1f, tween(250)) }
            launch {
                avatarScale.animateTo(
                    1f,
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
                )
            }
            launch { delay(150); ring1.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
            launch { delay(400); ring2.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
            launch {
                delay(300)
                launch { textAlpha.animateTo(1f, tween(400)) }
                textRise.animateTo(0f, tween(450, easing = FastOutSlowInEasing))
            }
        }
        delay(250)
        // Home starts loading now; the zoom covers the switch
        onEnter()
        coroutineScope {
            launch { zoom.animateTo(2.2f, tween(650, easing = FastOutSlowInEasing)) }
            launch { delay(150); exitAlpha.animateTo(0f, tween(500)) }
        }
        // Normally Home has opened by now; if not, give the remote back
        delay(2_000)
        onFinished()
    }

    // Takes the remote's keys while it plays, so nothing behind it is pressed
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent { true }
            .focusable()
            .alpha(exitAlpha.value)
            .background(Color.Black.copy(alpha = 0.78f * veil.value)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                scaleX = zoom.value
                scaleY = zoom.value
            },
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(320.dp)) {
                // Two rings spreading out from the picture
                listOf(ring1.value, ring2.value).forEach { progress ->
                    if (progress > 0f) {
                        Box(
                            modifier = Modifier
                                .size(150.dp)
                                .graphicsLayer {
                                    val s = 1f + progress * 1.1f
                                    scaleX = s
                                    scaleY = s
                                    alpha = (1f - progress) * 0.8f
                                }
                                .border(3.dp, Color(0xFF3FD0C9), CircleShape),
                        )
                    }
                }
                // A soft glow behind the picture
                Box(
                    modifier = Modifier
                        .size(210.dp)
                        .alpha(avatarAlpha.value * 0.55f)
                        .background(
                            Brush.radialGradient(listOf(Color(0xFF3FD0C9).copy(alpha = 0.6f), Color.Transparent)),
                            CircleShape,
                        ),
                )
                ProfileAvatarCircle(
                    name = profile.name,
                    colorHex = profile.avatarColorHex,
                    size = 150.dp,
                    avatarImageUrl = avatarImageUrl,
                    modifier = Modifier.graphicsLayer {
                        scaleX = avatarScale.value
                        scaleY = avatarScale.value
                        alpha = avatarAlpha.value
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = CleanText.t("Welcome, ${profile.name}", "أهلاً، ${profile.name}"),
                color = Color.White,
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer {
                    alpha = textAlpha.value
                    translationY = textRise.value * density
                },
            )
        }
    }
}
