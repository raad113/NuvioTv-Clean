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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.core.cleanstream.CleanText
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * NuvioTv-Clean: covers the picture while an AI nudity scene plays (the owner's choice:
 * the whole screen, not only body parts, December 2026). The picture is copied very small
 * (32 px wide) several times a second and stretched over the screen with a strong blur,
 * so movement and colours stay but nothing can be made out; the sound plays on. Until the
 * first copy arrives, or when the picture can't be copied (some players), the cover is a
 * plain dark screen.
 */
@Composable
internal fun CleanStreamAiBlurOverlay(controller: PlayerRuntimeController, modifier: Modifier = Modifier) {
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(controller) {
        while (isActive) {
            val copy = runCatching { controller.grabCleanStreamBlurFrame() }.getOrNull()
            if (copy != null) frame = copy.asImageBitmap()
            delay(150L)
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
