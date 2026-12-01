package com.nuvio.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanStreamConnectionCheck
import com.nuvio.tv.core.cleanstream.ConnectionProblem
import com.nuvio.tv.core.cleanstream.CleanText
import kotlinx.coroutines.delay

private const val CHECK_EVERY_MS = 60_000L
private const val NOTE_SHOWN_MS = 15_000L
/** A problem that lasts is mentioned again this often. */
private const val REMIND_EVERY_MS = 10 * 60_000L

/**
 * NuvioTv-Clean: runs the connection check once a minute and, when something is
 * wrong, shows a small note at the top of the screen for a few seconds. It never
 * takes the remote's focus. A lasting problem is mentioned again every 10 minutes,
 * and "Connection is back" shows once it works again.
 */
@Composable
fun CleanStreamConnectionNote() {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        delay(20_000) // let the app start first
        while (true) {
            runCatching { CleanStreamConnectionCheck.checkOnce(context) }
            delay(CHECK_EVERY_MS)
        }
    }
    val problem by CleanStreamConnectionCheck.problem.collectAsState()
    var text by remember { mutableStateOf<String?>(null) }
    var hadProblem by remember { mutableStateOf(false) }
    LaunchedEffect(problem) {
        val current = problem
        if (current == null) {
            if (hadProblem) {
                hadProblem = false
                text = CleanText.t("Connection is back", "عاد الاتصال")
                delay(5_000)
                text = null
            }
            return@LaunchedEffect
        }
        hadProblem = true
        while (true) {
            text = when (current) {
                ConnectionProblem.NO_INTERNET -> CleanText.t(
                    "No internet connection. Check the Wi-Fi or the VPN.",
                    "لا يوجد اتصال بالإنترنت. تحقق من الواي فاي أو الـ VPN.",
                )
                ConnectionProblem.NO_PICTURES -> CleanText.t(
                    "Posters can't load: the picture service can't be reached. A VPN may be blocking it.",
                    "لا يمكن تحميل الملصقات: خدمة الصور غير متاحة. قد يكون الـ VPN يحجبها.",
                )
                ConnectionProblem.NO_SKIP_SERVER -> CleanText.t(
                    "Can't reach the Nuvio Clean server. Scenes may not be skipped until it's back.",
                    "تعذر الوصول إلى خادم نوفيو كلين. قد لا يتم تخطي المشاهد حتى يعود.",
                )
            }
            delay(NOTE_SHOWN_MS)
            text = null
            delay(REMIND_EVERY_MS)
        }
    }

    val shown = text ?: return
    Popup(
        alignment = Alignment.TopCenter,
        offset = IntOffset(0, 24),
        properties = PopupProperties(focusable = false),
    ) {
        AnimatedVisibility(visible = true, enter = fadeIn(), exit = fadeOut()) {
            val shape = RoundedCornerShape(50)
            Box(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .background(Color(0xE6202833), shape)
                    .border(1.dp, Color(0xFFFFC94D).copy(alpha = 0.6f), shape)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text(text = shown, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
