package com.nuvio.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.cleanstream.CleanStreamSchedule
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Entry
import com.nuvio.tv.core.cleanstream.CleanStreamStarterAddons
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.ui.screens.schedule.ScheduleText
import java.time.LocalDate

/**
 * NuvioTv-Clean: the Schedule's reminder card on Home. On the day a reminded episode
 * or film comes out (or up to 3 days later when the TV was off), Home shows it once:
 * Open goes to the title, Close (or Back) just closes. A TV app gets no notifications
 * while it is closed, so this is the reminder.
 */
@Composable
fun CleanStreamReminderCard(
    schedule: CleanStreamSchedule,
    onOpen: (id: String, type: String, addonBaseUrl: String) -> Unit,
) {
    val entries by schedule.entries.collectAsState()
    val reminders by schedule.reminders.collectAsState()
    val starterOffer by CleanStreamStarterAddons.offer.collectAsState()
    val filterQuestion by CleanStreamFilterQuestion.showing.collectAsState()
    var due by remember { mutableStateOf<List<Entry>>(emptyList()) }
    LaunchedEffect(entries, reminders) {
        if (due.isEmpty()) due = schedule.dueReminders()
    }
    // Never on top of the starter add-ons question
    if (due.isEmpty() || starterOffer != null || filterQuestion) return
    val list = due
    val close = {
        schedule.markShown(list)
        due = emptyList()
    }
    val openFocus = remember(list) { FocusRequester() }
    LaunchedEffect(list) { runCatching { openFocus.requestFocus() } }
    val today = remember { LocalDate.now() }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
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
                text = if (list.size == 1) CleanText.t("⏰ Your reminder", "⏰ تذكيرك")
                else CleanText.t("⏰ Your reminders", "⏰ تذكيراتك"),
                color = Color(0xFFEEF2F8),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
            )
            list.take(3).forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = entry.poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(width = 54.dp, height = 80.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1A2129)),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(entry.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        ScheduleText.episodeLine(entry)?.let {
                            Text(it, color = Color(0xFFB4BFCE), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(outLine(entry, today), color = Color(0xFF7FE0C8), fontSize = 14.sp)
                    }
                }
            }
            if (list.size > 3) {
                Text(
                    CleanText.t("And ${list.size - 3} more in the Schedule.", "و${list.size - 3} أخرى في الجدول."),
                    color = Color(0xFF8D99AB),
                    fontSize = 13.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val first = list.first()
                ReminderButton(
                    text = if (first.episodeCode != null) CleanText.t("Open ${first.episodeCode}", "فتح ${first.episodeCode}")
                    else CleanText.t("Open", "فتح"),
                    primary = true,
                    modifier = Modifier.focusRequester(openFocus),
                ) {
                    close()
                    onOpen(first.id, first.type, first.addonBaseUrl.orEmpty())
                }
                ReminderButton(text = CleanText.t("Close", "إغلاق"), primary = false) { close() }
            }
        }
    }
}

private fun outLine(entry: Entry, today: LocalDate): String {
    val days = CleanStreamScheduleRules.daysUntil(entry.date, today) ?: 0
    val home = entry.kind == CleanStreamScheduleRules.Kind.DIGITAL
    return when {
        days == 0L && home -> CleanText.t("Out at home today", "متاح للمشاهدة المنزلية اليوم")
        days == 0L && entry.type == "movie" -> CleanText.t("Out today", "يصدر اليوم")
        days == 0L -> CleanText.t("New episode out today", "حلقة جديدة اليوم")
        else -> CleanText.t("Out · ", "صدر · ") + (ScheduleText.relative(entry.date, today) ?: "")
    }
}

@Composable
private fun ReminderButton(text: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
