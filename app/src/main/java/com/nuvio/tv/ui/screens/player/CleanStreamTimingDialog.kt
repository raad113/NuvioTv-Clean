package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlin.math.abs

/**
 * NuvioTv-Clean: "Skip timing for this film", opened with the timer button next to the shield (or a long press on the shield).
 * Moves every skip of the film earlier or later on this TV; the change applies
 * straight away so the viewer can check it, and is shared when the panel closes.
 */
@Composable
internal fun CleanStreamTimingDialog(
    offsetMs: Long,
    onAdjust: (Long) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    brightness: Float = 1f,
    onSendReport: () -> Unit = {},
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .playerControlsBrightness(brightness)
                .width(460.dp)
                .clip(RoundedCornerShape(NuvioTheme.radii.xl))
                .background(NuvioTheme.colors.BackgroundElevated)
        ) {
            Column(
                modifier = Modifier.padding(NuvioTheme.spacing.xl),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = com.nuvio.tv.core.cleanstream.CleanText.t("Skip timing for this film", "توقيت التخطي لهذا الفيلم"),
                    style = MaterialTheme.typography.headlineSmall,
                    color = NuvioTheme.colors.TextPrimary,
                )
                Text(
                    text = com.nuvio.tv.core.cleanstream.CleanText.t(
                        "Moves the scenes that have no timing information (mostly imported ones) when they come too early or too late. " +
                            "Scenes marked on this version are already in place. The change applies straight away.",
                        "يحرك المشاهد التي ليس لها معلومات توقيت (غالباً المستوردة) إذا جاءت مبكرة أو متأخرة. " +
                            "المشاهد المحددة على هذه النسخة في مكانها الصحيح. يطبق التغيير فوراً.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = describe(offsetMs),
                    style = MaterialTheme.typography.titleLarge,
                    color = NuvioTheme.colors.TextPrimary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                    Button(onClick = { onAdjust(-5_000L) }, colors = readable()) { Text("−5 s") }
                    Button(onClick = { onAdjust(-1_000L) }, modifier = Modifier.focusRequester(firstFocus), colors = readable()) { Text("−1 s") }
                    Button(onClick = { onAdjust(1_000L) }, colors = readable()) { Text("+1 s") }
                    Button(onClick = { onAdjust(5_000L) }, colors = readable()) { Text("+5 s") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                    Button(onClick = onReset, colors = readable()) { Text(com.nuvio.tv.core.cleanstream.CleanText.t("Reset", "إعادة ضبط")) }
                    Button(onClick = onDismiss, colors = readable()) { Text(com.nuvio.tv.core.cleanstream.CleanText.t("Done", "تم")) }
                }
                // NuvioTv-Clean: send what the app did with this film's timing, to find timing problems
                Button(onClick = onSendReport, colors = readable()) { Text(com.nuvio.tv.core.cleanstream.CleanText.t("Send sync report", "إرسال تقرير التوقيت")) }
                Row {
                }
            }
        }
    }
}

/** "Skips 6 s earlier", "Skips 2.5 s later" or "Skips as stored". */
private fun describe(offsetMs: Long): String {
    if (offsetMs == 0L) return com.nuvio.tv.core.cleanstream.CleanText.t("Scenes as stored", "المشاهد كما هي")
    val seconds = abs(offsetMs) / 1000.0
    val amount = if (seconds % 1.0 == 0.0) "${seconds.toLong()} s" else String.format(java.util.Locale.US, "%.1f s", seconds)
    return if (offsetMs < 0) com.nuvio.tv.core.cleanstream.CleanText.t("Scenes $amount earlier", "تقديم المشاهد $amount")
    else com.nuvio.tv.core.cleanstream.CleanText.t("Scenes $amount later", "تأخير المشاهد $amount")
}

/** The focused button is white: its text must be dark to be read. */
@Composable
private fun readable() = ButtonDefaults.colors(focusedContainerColor = Color.White, focusedContentColor = Color.Black)
