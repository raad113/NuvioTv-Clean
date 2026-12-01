package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanText

/*
 * NuvioTv-Clean: where the flagged scenes are, shown on the player's progress bar (the
 * owner's idea), so whoever watches sees how many there are and where. Scenes are red
 * stretches, word mutes small yellow marks; a line above the bar gives the counts.
 */

private val SceneColor = Color(0xFFFF5A6A)
private val MuteColor = Color(0xFFFFCC4D)

/** The marks drawn over the progress bar's track. */
@Composable
internal fun CleanStreamSkipMarks(marks: List<CleanStreamBarMark>, durationMs: Long, modifier: Modifier = Modifier) {
    if (marks.isEmpty() || durationMs <= 0) return
    Canvas(modifier = modifier) {
        val minScene = 3.dp.toPx()
        val muteWidth = 2.dp.toPx()
        val radius = CornerRadius(size.height * 0.3f, size.height * 0.3f)
        // Mutes first, so a scene drawn over the same moment stays visible
        marks.sortedBy { !it.mute }.forEach { mark ->
            val start = (mark.startMs.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
            val end = (mark.endMs.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
            if (mark.mute) {
                drawRect(
                    color = MuteColor,
                    topLeft = Offset(start, size.height * 0.15f),
                    size = Size(muteWidth, size.height * 0.7f),
                )
            } else {
                drawRoundRect(
                    color = SceneColor.copy(alpha = 0.9f),
                    topLeft = Offset(start, size.height * 0.2f),
                    size = Size((end - start).coerceAtLeast(minScene), size.height * 0.6f),
                    cornerRadius = radius,
                )
            }
        }
    }
}

/** "Nuvio Clean · 4 scenes · 2 muted words" above the progress bar. */
@Composable
internal fun CleanStreamSkipCount(marks: List<CleanStreamBarMark>) {
    if (marks.isEmpty()) return
    val scenes = marks.count { !it.mute }
    val mutes = marks.count { it.mute }
    val parts = buildList {
        if (scenes > 0) add(CleanText.t(if (scenes == 1) "1 scene" else "$scenes scenes", if (scenes == 1) "مشهد واحد" else "$scenes مشاهد"))
        if (mutes > 0) add(CleanText.t(if (mutes == 1) "1 muted word" else "$mutes muted words", if (mutes == 1) "كلمة مكتومة واحدة" else "$mutes كلمات مكتومة"))
    }
    Text(
        text = "Nuvio Clean · " + parts.joinToString(" · "),
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 13.sp,
    )
}
