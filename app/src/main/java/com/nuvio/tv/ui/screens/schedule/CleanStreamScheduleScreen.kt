package com.nuvio.tv.ui.screens.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.cleanstream.CleanStreamBadges
import com.nuvio.tv.core.cleanstream.CleanStreamSchedule
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Entry
import com.nuvio.tv.core.cleanstream.CleanText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject

/*
 * NuvioTv-Clean: the Schedule screen (side menu > Schedule; the owner's request,
 * December 2026, after nuvio-native-legacy's "Agenda"). On the left the title in
 * focus, large; on the right a timeline of the followed shows' next episodes and the
 * followed films' release dates, or the same dates on a month grid. OK on a title:
 * Open, Remind me.
 */

private val Stage = Color(0xFF07090C)
private val Mint = Color(0xFF7FE0C8)
private val Teal = Color(0xFF3FD0C9)
private val Soft = Color(0xFFB4BFCE)
private val Edge = Color.White.copy(alpha = 0.14f)

@HiltViewModel
class CleanStreamScheduleViewModel @Inject constructor(
    val schedule: CleanStreamSchedule,
) : ViewModel() {
    init { schedule.refresh() }
}

@Composable
fun CleanStreamScheduleScreen(
    onOpenTitle: (id: String, type: String, addonBaseUrl: String?, season: Int?, episode: Int?) -> Unit,
    viewModel: CleanStreamScheduleViewModel = hiltViewModel(),
) {
    val schedule = viewModel.schedule
    val entries by schedule.entries.collectAsState()
    val loading by schedule.loading.collectAsState()
    val reminders by schedule.reminders.collectAsState()
    val badges by CleanStreamBadges.badges.collectAsState()
    val today = remember { LocalDate.now() }

    var monthView by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf<Entry?>(null) }
    var focusedDay by remember { mutableStateOf<LocalDate?>(null) }
    var dialogEntries by remember { mutableStateOf<List<Entry>?>(null) }
    LaunchedEffect(entries) { if (focused == null || focused !in entries) focused = entries.firstOrNull() }

    Box(modifier = Modifier.fillMaxSize().background(Stage)) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Left: the title in focus
            FocusedPanel(
                entry = focused,
                day = if (monthView) focusedDay else null,
                dayEntries = if (monthView) focusedDay?.let { d -> entries.filter { it.date?.startsWith(d.toString()) == true } } else null,
                reminderOn = focused?.id in reminders,
                badge = focused?.id?.substringBefore(':')?.let { badges[it] },
                today = today,
                modifier = Modifier.weight(0.42f).fillMaxHeight(),
            )
            // Right: header, then the timeline or the month
            Column(modifier = Modifier.weight(0.58f).fillMaxHeight().padding(top = 28.dp, end = 32.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = CleanText.t("Schedule", "الجدول"),
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Chip(CleanText.t("List", "القائمة"), selected = !monthView) { monthView = false }
                    Chip(CleanText.t("Month", "الشهر"), selected = monthView) { monthView = true }
                }
                Spacer(Modifier.height(14.dp))
                when {
                    entries.isEmpty() && loading -> Message(CleanText.t("Loading your shows and films…", "جارٍ تحميل مسلسلاتك وأفلامك…"))
                    entries.isEmpty() -> Message(CleanText.t(
                        "Nothing to show yet. Add shows and films to your Library, or start watching a show, and their next dates appear here.",
                        "لا شيء بعد. أضف مسلسلات وأفلاماً إلى المكتبة، أو ابدأ بمشاهدة مسلسل، وستظهر مواعيدها القادمة هنا.",
                    ))
                    monthView -> MonthView(
                        entries = entries,
                        reminders = reminders,
                        today = today,
                        onFocusDay = { day, first -> focusedDay = day; first?.let { focused = it } },
                        onOpenDay = { list -> if (list.isNotEmpty()) dialogEntries = list },
                    )
                    else -> TimelineList(
                        entries = entries,
                        reminders = reminders,
                        badges = badges,
                        today = today,
                        onFocus = { focused = it },
                        onOpen = { dialogEntries = listOf(it) },
                    )
                }
            }
        }
        dialogEntries?.let { list ->
            EntryDialog(
                entries = list,
                reminders = reminders,
                today = today,
                onToggleReminder = { schedule.toggleReminder(it.id) },
                onOpen = { e ->
                    dialogEntries = null
                    onOpenTitle(e.id, e.type, e.addonBaseUrl, e.season, e.episode)
                },
                onDismiss = { dialogEntries = null },
            )
        }
    }
}

/* ------------------------------------------------------------------ */

@Composable
private fun FocusedPanel(
    entry: Entry?,
    day: LocalDate?,
    dayEntries: List<Entry>?,
    reminderOn: Boolean,
    badge: CleanStreamBadges.Badge?,
    today: LocalDate,
    modifier: Modifier,
) {
    Box(modifier = modifier) {
        val picture = entry?.still ?: entry?.backdrop
        if (picture != null && (day == null || !dayEntries.isNullOrEmpty())) {
            AsyncImage(
                model = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.horizontalGradient(listOf(Stage.copy(alpha = 0.35f), Stage.copy(alpha = 0.85f), Stage))
            )
        )
        Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Stage.copy(alpha = 0.9f)))))
        Column(
            modifier = Modifier.fillMaxSize().padding(start = 40.dp, end = 28.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (day != null) {
                Text(ScheduleText.fullDate(day, today), color = Mint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                if (dayEntries.isNullOrEmpty()) {
                    Text(CleanText.t("Nothing on this day", "لا شيء في هذا اليوم"), color = Soft, fontSize = 15.sp)
                    return@Column
                }
            }
            if (entry == null) return@Column
            Text(entry.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            ScheduleText.episodeLine(entry)?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = Color.White.copy(alpha = 0.9f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Text(ScheduleText.whenLine(entry, today), color = Mint, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            val extras = listOfNotNull(
                ScheduleText.episodeTypeTag(entry),
                entry.network,
                entry.runtime?.let { CleanText.t("$it min", "$it دقيقة") },
            )
            if (extras.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(extras.joinToString(" · "), color = Soft, fontSize = 14.sp)
            }
            CleanLine(badge)
            if (reminderOn) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Alarm, contentDescription = null, tint = Mint, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(CleanText.t("Reminder on: shown on Home on the day", "التذكير مفعّل: يظهر في الرئيسية في يومه"), color = Mint, fontSize = 13.sp)
                }
            }
            entry.overview?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis, lineHeight = 20.sp)
            }
        }
    }
}

/** The Nuvio Clean shield: scenes marked and confirmed, or marked but not all confirmed. */
@Composable
private fun CleanLine(badge: CleanStreamBadges.Badge?) {
    if (badge == null || (!badge.clean && !badge.hasUnconfirmed)) return
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (badge.clean) Icons.Filled.Shield else Icons.Outlined.Shield,
            contentDescription = null,
            tint = if (badge.clean) Mint else Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            if (badge.clean) CleanText.t("Nuvio Clean: scenes marked", "نوفيو كلين: المشاهد محددة")
            else CleanText.t("Nuvio Clean: scenes marked, not all confirmed", "نوفيو كلين: مشاهد محددة، لم تُؤكد كلها"),
            color = if (badge.clean) Mint else Color.White.copy(alpha = 0.75f),
            fontSize = 13.sp,
        )
    }
}

/* ------------------------------------------------------------------ */

@Composable
private fun TimelineList(
    entries: List<Entry>,
    reminders: Set<String>,
    badges: Map<String, CleanStreamBadges.Badge>,
    today: LocalDate,
    onFocus: (Entry) -> Unit,
    onOpen: (Entry) -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val grouped = remember(entries) { entries.groupBy { CleanStreamScheduleRules.group(it, today) } }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 48.dp),
    ) {
        val firstId = entries.firstOrNull()?.id
        grouped.forEach { (group, list) ->
            item(key = "h_$group") {
                Text(
                    ScheduleText.groupTitle(group).uppercase(),
                    color = Teal,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp, start = 4.dp),
                )
            }
            items(list, key = { "e_${it.id}" }) { entry ->
                val requester = if (entry.id == firstId) first else null
                TimelineRow(
                    entry = entry,
                    reminderOn = entry.id in reminders,
                    badge = badges[entry.id.substringBefore(':')],
                    today = today,
                    focusRequester = requester,
                    onFocus = { onFocus(entry) },
                    onClick = { onOpen(entry) },
                )
            }
        }
    }
}

@Composable
private fun TimelineRow(
    entry: Entry,
    reminderOn: Boolean,
    badge: CleanStreamBadges.Badge?,
    today: LocalDate,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val date = entry.date?.let { runCatching { LocalDate.parse(it.substring(0, 10)) }.getOrNull() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .background(if (isFocused) Color.White.copy(alpha = 0.12f) else Color.Transparent, shape)
            .border(1.dp, if (isFocused) Color.White.copy(alpha = 0.55f) else Color.Transparent, shape)
            .onFocusChanged { isFocused = it.isFocused; if (it.isFocused) onFocus() }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The day, like a calendar page
        Column(modifier = Modifier.width(54.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (date != null) {
                Text(ScheduleText.weekdayShort(date), color = Soft, fontSize = 11.sp)
                Text("${date.dayOfMonth}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                if (date.monthValue != today.monthValue || date.year != today.year) {
                    Text(ScheduleText.monthName(date.monthValue).take(3), color = Soft, fontSize = 11.sp)
                }
            } else {
                Text("—", color = Soft, fontSize = 20.sp)
            }
        }
        Spacer(Modifier.width(10.dp))
        AsyncImage(
            model = entry.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 50.dp, height = 74.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1A2129)),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ScheduleText.episodeLine(entry)?.let {
                Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(ScheduleText.whenLine(entry, today), color = Mint, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (badge != null && (badge.clean || badge.hasUnconfirmed)) {
            Icon(
                if (badge.clean) Icons.Filled.Shield else Icons.Outlined.Shield,
                contentDescription = null,
                tint = if (badge.clean) Mint else Color.White.copy(alpha = 0.6f),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
        }
        if (reminderOn) {
            Icon(Icons.Filled.Alarm, contentDescription = null, tint = Mint, modifier = Modifier.size(20.dp))
        }
    }
}

/* ------------------------------------------------------------------ */

@Composable
private fun MonthView(
    entries: List<Entry>,
    reminders: Set<String>,
    today: LocalDate,
    onFocusDay: (LocalDate, Entry?) -> Unit,
    onOpenDay: (List<Entry>) -> Unit,
) {
    var month by remember { mutableStateOf(today.withDayOfMonth(1)) }
    val byDay = remember(entries) { entries.filter { it.date != null }.groupBy { it.date!!.substring(0, 10) } }
    val todayRequester = remember { FocusRequester() }
    LaunchedEffect(month) { runCatching { todayRequester.requestFocus() } }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Chip("‹", selected = false) { month = month.minusMonths(1) }
            Text(
                "${ScheduleText.monthName(month.monthValue)} ${month.year}",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(220.dp),
            )
            Chip("›", selected = false) { month = month.plusMonths(1) }
        }
        Spacer(Modifier.height(10.dp))
        // Weekday names, Sunday first
        Row(modifier = Modifier.fillMaxWidth()) {
            (0 until 7).forEach { i ->
                val d = LocalDate.of(2026, 11, 29).plusDays(i.toLong()) // a Sunday
                Text(
                    ScheduleText.weekdayShort(d),
                    color = Soft,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f).padding(start = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        val grid = CleanStreamScheduleRules.monthGrid(month.year, month.monthValue)
        // The day that takes the focus first: today in this month, else the 1st
        val focusDay = if (today.year == month.year && today.monthValue == month.monthValue) today else month
        grid.chunked(7).forEach { week ->
            if (week.all { it == null }) return@forEach
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                week.forEach { day ->
                    Box(modifier = Modifier.weight(1f)) {
                        if (day != null) {
                            val list = byDay[day.toString()].orEmpty()
                            DayCell(
                                day = day,
                                entries = list,
                                isToday = day == today,
                                hasReminder = list.any { it.id in reminders },
                                focusRequester = if (day == focusDay) todayRequester else null,
                                onFocus = { onFocusDay(day, list.firstOrNull()) },
                                onClick = { onOpenDay(list) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: LocalDate,
    entries: List<Entry>,
    isToday: Boolean,
    hasReminder: Boolean,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .background(
                when {
                    isFocused -> Color.White.copy(alpha = 0.18f)
                    entries.isNotEmpty() -> Teal.copy(alpha = 0.12f)
                    else -> Color.White.copy(alpha = 0.03f)
                },
                shape,
            )
            .border(
                if (isFocused || isToday) 1.5.dp else 1.dp,
                when {
                    isFocused -> Color.White.copy(alpha = 0.8f)
                    isToday -> Mint
                    else -> Edge
                },
                shape,
            )
            .onFocusChanged { isFocused = it.isFocused; if (it.isFocused) onFocus() }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${day.dayOfMonth}",
                color = if (isToday) Mint else Color.White,
                fontSize = 15.sp,
                fontWeight = if (isToday || entries.isNotEmpty()) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            if (hasReminder) Icon(Icons.Filled.Alarm, contentDescription = null, tint = Mint, modifier = Modifier.size(12.dp))
        }
        if (entries.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                entries.first().title + if (entries.size > 1) " +${entries.size - 1}" else "",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 10.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 12.sp,
            )
        }
    }
}

/* ------------------------------------------------------------------ */

@Composable
private fun EntryDialog(
    entries: List<Entry>,
    reminders: Set<String>,
    today: LocalDate,
    onToggleReminder: (Entry) -> Unit,
    onOpen: (Entry) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Column(
            modifier = Modifier
                .width(520.dp)
                .background(Brush.verticalGradient(listOf(Color(0xF21A2229), Color(0xF20D1216))), RoundedCornerShape(24.dp))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            entries.forEachIndexed { index, entry ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ScheduleText.episodeLine(entry)?.let { Text(it, color = Soft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Text(ScheduleText.whenLine(entry, today), color = Mint, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DialogButton(
                            text = if (entry.episodeCode != null) CleanText.t("Open ${entry.episodeCode}", "فتح ${entry.episodeCode}") else CleanText.t("Open", "فتح"),
                            focusRequester = if (index == 0) first else null,
                        ) { onOpen(entry) }
                        // A film reminder waiting for an add-on can still be turned off after the date
                        if (CleanStreamScheduleRules.canRemind(entry, today) || entry.id in reminders) {
                            val on = entry.id in reminders
                            DialogButton(
                                text = if (on) CleanText.t("⏰ Reminder on ✓", "⏰ التذكير مفعّل ✓") else CleanText.t("⏰ Remind me", "⏰ ذكّرني"),
                                highlighted = on,
                            ) { onToggleReminder(entry) }
                        }
                    }
                }
            }
            Text(
                CleanText.t(
                    "A TV app can't notify you while it is closed: a reminder shows in the reminders window (the bell) the next time Nuvio Clean is opened. A film's reminder comes once one of your add-ons has it in 4K (or in HD after 14 days).",
                    "لا يستطيع التطبيق التنبيه وهو مغلق: يظهر التذكير في نافذة التذكيرات (الجرس) عند فتح نوفيو كلين. تذكير الفيلم يأتي عندما تتوفر نسخة 4K في إحدى إضافاتك (أو HD بعد 14 يوماً).",
                ),
                color = Soft.copy(alpha = 0.8f),
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun DialogButton(
    text: String,
    focusRequester: FocusRequester? = null,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .background(
                when {
                    isFocused -> Color.White.copy(alpha = 0.24f)
                    highlighted -> Mint.copy(alpha = 0.22f)
                    else -> Color.White.copy(alpha = 0.07f)
                },
                shape,
            )
            .border(if (isFocused) 1.5.dp else 1.dp, if (isFocused) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.25f), shape)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(text, color = if (highlighted && !isFocused) Mint else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .background(
                when {
                    isFocused -> Color.White.copy(alpha = 0.24f)
                    selected -> Teal.copy(alpha = 0.25f)
                    else -> Color.White.copy(alpha = 0.06f)
                },
                shape,
            )
            .border(1.dp, if (isFocused) Color.White.copy(alpha = 0.8f) else if (selected) Teal else Edge, shape)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
    ) {
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun Message(text: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopStart) {
        Text(text, color = Soft, fontSize = 16.sp, lineHeight = 22.sp)
    }
}
