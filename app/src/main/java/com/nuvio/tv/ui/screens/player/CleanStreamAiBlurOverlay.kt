package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.core.cleanstream.CleanText
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * NuvioTv-Clean: covers the picture while an AI nudity scene plays (the owner's choice:
 * the whole screen, not only body parts, December 2026). The picture is copied very small
 * (32 px wide) about twice a second and stretched over the screen with a strong blur,
 * so movement and colours stay but nothing can be made out; the sound plays on. Until the
 * first copy arrives, or when the picture can't be copied (some players), the cover is a
 * plain dark screen. The subtitle line is drawn on top, so it can still be read.
 */
@Composable
internal fun CleanStreamAiBlurOverlay(controller: PlayerRuntimeController, modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(controller) {
        while (isActive) {
            val copy = runCatching { controller.grabCleanStreamBlurFrame() }.getOrNull()
            if (copy != null) frame = copy.asImageBitmap()
            // About twice a second is enough for soft colours; copying the picture more often
            // made it fall behind the sound on a MediaTek TV (4K Dolby Vision, build 248)
            delay(500L)
        }
    }
    Box(modifier.background(Color(0xFF0E1216))) {
        frame?.let { picture ->
            Image(
                bitmap = picture,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                // Smooth stretching: on Android 11 and older (no blur effect) this is the blur
                filterQuality = FilterQuality.Low,
                modifier = Modifier.fillMaxSize().blur(48.dp),
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        // The subtitle stays readable on the blur (the owner's request, December 2026): the
        // player draws it under this cover, so the line on screen is drawn again on top
        val cue by controller.subtitleCueTracker.state.collectAsState()
        if (cue.visible && cue.text.isNotBlank()) {
            BasicText(
                text = cue.text,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 30.sp,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(Color.Black, Offset(2f, 2f), 6f),
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 48.dp, end = 48.dp, bottom = 56.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        BasicText(
            text = CleanText.t("Nuvio Clean · scene hidden", "Nuvio Clean · مشهد مخفي"),
            style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}
