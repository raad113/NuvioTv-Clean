package com.nuvio.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamStarterAddons
import com.nuvio.tv.core.cleanstream.CleanText

/**
 * NuvioTv-Clean: the one-time "Add the recommended add-ons?" question (see
 * CleanStreamStarterAddons). Shown on Home once per add-on set; Back counts as
 * "No thanks", so it never comes back.
 */
@Composable
fun CleanStreamStarterAddonsDialog() {
    val offer by CleanStreamStarterAddons.offer.collectAsState()
    val current = offer ?: return
    val yesFocus = remember(current) { FocusRequester() }
    LaunchedEffect(current) { runCatching { yesFocus.requestFocus() } }

    Dialog(
        onDismissRequest = { CleanStreamStarterAddons.answer(accept = false) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .background(Color(0xFF161C26), shape)
                .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
                .padding(horizontal = 32.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = CleanText.t("Add the recommended add-ons?", "إضافة الإضافات المقترحة؟"),
                color = Color(0xFFEEF2F8),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = CleanText.t(
                    "Add-ons bring the films, shows and lists you browse. If you're new to add-ons, these get you started. You can remove them later in Settings > Add-ons.",
                    "الإضافات تجلب الأفلام والمسلسلات والقوائم التي تتصفحها. إن كنت جديداً عليها فهذه تساعدك على البدء. يمكنك إزالتها لاحقاً من الإعدادات > الإضافات.",
                ),
                color = Color(0xFFB4BFCE),
                fontSize = 16.sp,
                lineHeight = 22.sp,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                current.addons.forEach { addon ->
                    Text(text = "•  ${addon.name}", color = Color(0xFFEEF2F8), fontSize = 16.sp)
                }
            }
            Text(
                text = CleanText.t("You'll only be asked once.", "لن يُطرح هذا السؤال إلا مرة واحدة."),
                color = Color(0xFF8D99AB),
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StarterButton(
                    text = CleanText.t("Add them", "أضفها"),
                    primary = true,
                    onClick = { CleanStreamStarterAddons.answer(accept = true) },
                    modifier = Modifier.focusRequester(yesFocus),
                )
                StarterButton(
                    text = CleanText.t("No thanks", "لا، شكراً"),
                    primary = false,
                    onClick = { CleanStreamStarterAddons.answer(accept = false) },
                )
            }
        }
    }
}

@Composable
private fun StarterButton(text: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    val teal = Color(0xFF3FD0C9)
    Box(
        modifier = modifier
            .background(
                when {
                    focused && primary -> teal
                    focused -> Color.White.copy(alpha = 0.22f)
                    primary -> teal.copy(alpha = 0.18f)
                    else -> Color.White.copy(alpha = 0.06f)
                },
                shape,
            )
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.25f), shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (focused && primary) Color(0xFF0D1117) else Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
