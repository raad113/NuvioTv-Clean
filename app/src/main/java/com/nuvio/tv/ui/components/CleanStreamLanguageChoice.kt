package com.nuvio.tv.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamLanguage

/**
 * NuvioTv-Clean: "English · العربية", asked once at the first start (the owner's request).
 * The choice sets the menus, Nuvio Clean's texts, the row names and the films'
 * information; the screen is drawn again in the new language. It can be changed later
 * in Settings > Nuvio Clean. Back keeps English.
 */
@Composable
fun CleanStreamFirstLanguageQuestion() {
    val context = LocalContext.current
    var show by remember { mutableStateOf(!CleanStreamLanguage.wasAsked(context)) }
    if (!show) return
    Dialog(
        onDismissRequest = {
            CleanStreamLanguage.markAsked(context)
            show = false
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xE6070A0F)), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .background(Color(0xFF141B24), RoundedCornerShape(20.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 40.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text("Choose your language · اختر لغتك", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Menus, settings, rows and film information · القوائم والإعدادات والصفوف ومعلومات الأفلام",
                    color = Color(0xFFB4BFCE),
                    fontSize = 15.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    LanguageButton("English", first = true) { chooseLanguage(context, arabic = false) }
                    LanguageButton("العربية", first = false) { chooseLanguage(context, arabic = true) }
                }
            }
        }
    }
}

/** Apply the language everywhere and draw the screen again in it. */
fun chooseLanguage(context: Context, arabic: Boolean) {
    // The first start's answer is also the language of profiles that have none of their own
    if (!CleanStreamLanguage.wasAsked(context)) CleanStreamLanguage.setDefault(context, arabic)
    CleanStreamLanguage.set(context, arabic)
    CleanStreamLanguage.setForProfile(context, com.nuvio.tv.core.cleanstream.CleanStreamSettings.currentProfileId, arabic)
    context.findCleanStreamActivity()?.recreate()
}

private tailrec fun Context.findCleanStreamActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findCleanStreamActivity()
    else -> null
}

@Composable
private fun LanguageButton(label: String, first: Boolean, onClick: () -> Unit) {
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    if (first) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .width(200.dp)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyUp && (e.key == Key.Enter || e.key == Key.DirectionCenter || e.key == Key.NumPadEnter)) {
                    onClick(); true
                } else false
            }
            .focusable()
            // Touch screens (phones) too
            .pointerInput(Unit) { detectTapGestures { onClick() } }
            .background(if (focused) Color(0xFF3FD0C9) else Color.White.copy(alpha = 0.08f), shape)
            .border(2.dp, if (focused) Color.White else Color.White.copy(alpha = 0.15f), shape)
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (focused) Color(0xFF0B1116) else Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}
