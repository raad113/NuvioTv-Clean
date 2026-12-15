package com.nuvio.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.cleanstream.CleanStreamOpening
import com.nuvio.tv.core.cleanstream.CleanStreamSchedule
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Entry
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Notice
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.ui.screens.schedule.ScheduleText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * NuvioTv-Clean: the reminders window (the owner's design, December 2026). A small glass bell
 * in the top right of every screen (not while a film plays) with the number of new items. It
 * lists the Schedule's reminders whose day has come and new episodes of followed shows, for
 * 3 days (`CleanStreamScheduleRules.notices`), then the Schedule's own titles from tomorrow on
 * (`upcoming`). It opens by itself for 5 s each time the app comes to the screen, once the
 * Schedule has loaded with something to show, and for 5 s when a new item appears. A reminded
 * film comes on its digital (at home) date, never before, highlighted in gold as released, for
 * 3 days or until opened or closed, which ends its reminder. New episodes show one line
 * of their story. It waits while another question or the update banner is on screen ([Host] busy).
 *
 * It never uses the screen's focus. Up from the top of a screen, or a Guide / Info / Bookmark /
 * Notifications key, opens it "for the remote": from then on MainActivity hands the arrows, OK
 * and Back to [handleKey] until Back (or a choice) leaves it. Builds 271-272 moved focus into
 * the list instead, and Home took it back to its rows each time they refreshed (opening the
 * list refreshes the Schedule, so "Coming up" changed under it); the owner could choose nothing.
 * nuvio-native-legacy's reminder card reads the keys itself the same way.
 */
object CleanStreamNoticeBell {
    /** True while the bell is on screen (MainActivity sends the remote keys only then). */
    @Volatile var shown: Boolean = false
        internal set

    /** True while the viewer is moving inside the list: every arrow, OK and Back goes to it. */
    @Volatile var navigating: Boolean = false
        private set

    private enum class Cmd { ENTER, UP, DOWN, LEFT, RIGHT, OK, BACK }
    private val commands = MutableSharedFlow<Cmd>(extraBufferCapacity = 16)

    /** The key whose key-up must still be swallowed (its key-down went to the list). */
    @Volatile private var swallowUp: Int? = null

    /** A remote key asked for the window (Guide, Info...). */
    fun requestOpen(): Boolean = enter()

    /** Up from the top of a screen, with nowhere else to go. */
    internal fun focusFromTop(): Boolean = enter()

    private fun enter(): Boolean {
        if (!shown) return false
        navigating = true
        commands.tryEmit(Cmd.ENTER)
        return true
    }

    /**
     * Called first by MainActivity.dispatchKeyEvent. While the list is open for the remote it
     * takes the arrows, OK and Back (acting on the key-down, swallowing the key-up too, so an
     * OK that opened a title never "clicks" the next screen).
     */
    fun handleKey(event: android.view.KeyEvent): Boolean {
        val code = event.keyCode
        val up = event.action == android.view.KeyEvent.ACTION_UP
        swallowUp?.let { held ->
            if (code == held) {
                if (up) swallowUp = null
                return true
            }
        }
        if (!navigating) return false
        val cmd = when (code) {
            android.view.KeyEvent.KEYCODE_DPAD_UP -> Cmd.UP
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> Cmd.DOWN
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> Cmd.LEFT
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> Cmd.RIGHT
            android.view.KeyEvent.KEYCODE_DPAD_CENTER,
            android.view.KeyEvent.KEYCODE_ENTER,
            android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> Cmd.OK
            android.view.KeyEvent.KEYCODE_BACK,
            android.view.KeyEvent.KEYCODE_ESCAPE,
            android.view.KeyEvent.KEYCODE_GUIDE,
            android.view.KeyEvent.KEYCODE_INFO,
            android.view.KeyEvent.KEYCODE_BOOKMARK,
            android.view.KeyEvent.KEYCODE_NOTIFICATION -> Cmd.BACK
            else -> return false
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0 || cmd == Cmd.UP || cmd == Cmd.DOWN) commands.tryEmit(cmd)
            swallowUp = code
        }
        return true
    }

    private fun leave() {
        navigating = false
    }

    // 5 s each (the owner, after build 271: 15 s and 10 s were too long)
    const val OPENING_SHOW_MS = 5_000L
    const val NEW_ITEM_SHOW_MS = 5_000L
    private const val MAX_ROWS = 4
    private const val LOAD_WAIT_MS = 30_000L

    /** What the list shows: new items (with ✕), then Schedule titles, then the button. */
    private data class Layout(val newRows: List<Notice>, val laterRows: List<Notice>, val more: Int) {
        val rows: List<Notice> get() = newRows + laterRows
        /** The "Open the Schedule" button is the item after the rows. */
        val count: Int get() = newRows.size + laterRows.size + 1
        fun hasClose(i: Int) = i < newRows.size
    }

    private fun layoutOf(notices: List<Notice>, upcoming: List<Notice>): Layout {
        val room = if (notices.isEmpty()) MAX_ROWS else (MAX_ROWS - notices.size).coerceIn(0, 2)
        val newRows = notices.take(MAX_ROWS)
        val laterRows = if (room > 0) upcoming.take(room) else emptyList()
        return Layout(newRows, laterRows, (notices.size - newRows.size) + (upcoming.size - laterRows.size))
    }

    @Composable
    fun Host(
        schedule: CleanStreamSchedule,
        profileId: Int,
        hidden: Boolean,
        /** Another question or the update banner is on screen: the window waits. */
        busy: Boolean = false,
        onOpen: (Entry) -> Unit,
        onOpenSchedule: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val entries by schedule.entries.collectAsState()
        val reminders by schedule.reminders.collectAsState()
        val dismissed by schedule.dismissed.collectAsState()
        val loadedFor by schedule.loadedFor.collectAsState()
        val loading by schedule.loading.collectAsState()
        val opens by CleanStreamOpening.opens.collectAsState()
        val openingVisible by CleanStreamOpening.visible.collectAsState()
        var today by remember { mutableStateOf(LocalDate.now()) }
        val notices = remember(entries, reminders, dismissed, today) { schedule.notices(today) }
        val busyNow by rememberUpdatedState(busy)
        val upcoming = remember(entries, reminders, today) { schedule.upcoming(today) }
        val layout = remember(notices, upcoming) { layoutOf(notices, upcoming) }
        var seen by remember(profileId) { mutableStateOf(schedule.seenKeys()) }
        // Keys already announced in this run (a new one opens the window for a moment)
        var known by remember(profileId) { mutableStateOf<Set<String>?>(null) }

        var expanded by remember { mutableStateOf(false) }
        // The viewer is moving in the list (keys come through handleKey)
        var active by remember { mutableStateOf(false) }
        // Selected item (rows, then the Schedule button) and column (0 = the title, 1 = ✕)
        var sel by remember { mutableIntStateOf(0) }
        var col by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        var autoJob by remember { mutableStateOf<Job?>(null) }
        val visible = !hidden && !openingVisible
        SideEffect { shown = visible }

        fun markSeen(list: List<Notice>) {
            if (list.isEmpty()) return
            schedule.markShown(list)
            seen = seen + list.map { it.key }
        }
        fun showFor(ms: Long) {
            expanded = true
            autoJob?.cancel()
            autoJob = scope.launch {
                delay(ms)
                if (!active) expanded = false
            }
        }
        fun close() {
            active = false
            leave()
            expanded = false
        }
        // Opening a reminded film that is out at home, or closing it, ends its reminder (as nuvio-native-legacy)
        fun open(notice: Notice) {
            // Opened = seen: it leaves the window (Library films have no reminder to end)
            if (notice.atHome) {
                schedule.dismiss(notice)
                schedule.finishFilmReminder(notice.entry.id)
            }
        }
        fun dismiss(notice: Notice) {
            schedule.dismiss(notice)
            if (notice.atHome) schedule.finishFilmReminder(notice.entry.id)
        }

        // A new day at midnight while the app is open
        LaunchedEffect(Unit) {
            while (true) {
                delay(60_000L)
                val now = LocalDate.now()
                if (now != today) {
                    today = now
                    schedule.refresh(force = true)
                }
            }
        }

        // Each time the app comes to the screen (and when the profile changes)
        LaunchedEffect(opens, profileId) {
            today = LocalDate.now()
            known = null
            schedule.refresh()
            // Only once the Schedule has loaded and has something to show (the owner, after
            // build 271: it had opened while still searching); not on top of the opening
            // animation or a playing film.
            val start = System.currentTimeMillis()
            while (schedule.loadedFor.value != profileId && System.currentTimeMillis() - start < LOAD_WAIT_MS) delay(500L)
            val now = LocalDate.now()
            known = schedule.notices(now).map { it.key }.toSet()
            if (schedule.loadedFor.value != profileId) return@LaunchedEffect
            if (schedule.notices(now).isEmpty() && schedule.upcoming(now).isEmpty()) return@LaunchedEffect
            while (CleanStreamOpening.visible.value || !shown || busyNow) delay(300L)
            if (!active) showFor(OPENING_SHOW_MS)
        }

        // Something new while the app is open (waits until a film stops)
        LaunchedEffect(notices, visible, loadedFor, busy) {
            val before = known ?: return@LaunchedEffect
            val fresh = notices.filter { it.key !in before }
            if (fresh.isEmpty() || !visible || busy) return@LaunchedEffect
            known = before + fresh.map { it.key }
            if (!expanded) showFor(NEW_ITEM_SHOW_MS)
        }

        // While open, everything listed counts as seen
        LaunchedEffect(expanded, notices) {
            if (expanded) markSeen(notices.filter { it.key !in seen })
        }

        LaunchedEffect(hidden) { if (hidden) close() }
        // A question or the update banner came up: the window shown by itself steps aside
        LaunchedEffect(busy) { if (busy && !active) expanded = false }

        // The selection stays on a real item when the list changes
        LaunchedEffect(layout) {
            sel = sel.coerceIn(0, layout.count - 1)
            if (!layout.hasClose(sel)) col = 0
        }

        // Remote keys while the list is open for the remote
        val currentLayout by rememberUpdatedState(layout)
        val currentOnOpen by rememberUpdatedState(onOpen)
        val currentOnOpenSchedule by rememberUpdatedState(onOpenSchedule)
        LaunchedEffect(Unit) {
            commands.collect { cmd ->
                val l = currentLayout
                val last = l.count - 1
                when (cmd) {
                    Cmd.ENTER -> {
                        autoJob?.cancel()
                        expanded = true
                        active = true
                        sel = 0
                        col = 0
                    }
                    Cmd.UP -> if (sel > 0) {
                        sel--
                        if (!l.hasClose(sel)) col = 0
                    }
                    Cmd.DOWN -> if (sel < last) {
                        sel++
                        if (!l.hasClose(sel)) col = 0
                    }
                    Cmd.RIGHT -> if (l.hasClose(sel)) col = 1
                    Cmd.LEFT -> col = 0
                    Cmd.BACK -> close()
                    Cmd.OK -> {
                        val rows = l.rows
                        when {
                            sel >= rows.size -> {
                                close()
                                currentOnOpenSchedule()
                            }
                            col == 1 && l.hasClose(sel) -> {
                                dismiss(rows[sel])
                                col = 0
                            }
                            else -> {
                                val notice = rows[sel]
                                close()
                                open(notice)
                                currentOnOpen(notice.entry)
                            }
                        }
                    }
                }
            }
        }

        if (!visible) return

        val unseen = notices.count { it.key !in seen }
        Column(modifier = modifier, horizontalAlignment = Alignment.End) {
            Bell(
                count = unseen,
                lit = active,
                // Taps on touch screens; the remote never focuses it
                onClick = { if (expanded) close() else showFor(OPENING_SHOW_MS) },
            )
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                Panel(
                    layout = layout,
                    noNew = notices.isEmpty(),
                    loading = loading || loadedFor != profileId,
                    today = today,
                    sel = if (active) sel else -1,
                    col = col,
                    onOpen = { notice ->
                        close()
                        open(notice)
                        onOpen(notice.entry)
                    },
                    onOpenSchedule = {
                        close()
                        onOpenSchedule()
                    },
                    onDismiss = { notice -> dismiss(notice) },
                )
            }
        }
    }

    /** Nothing in the window ever takes the screen's focus; taps still work. */
    private val NoFocus = Modifier.focusProperties { canFocus = false }

    @Composable
    private fun Bell(count: Int, lit: Boolean, onClick: () -> Unit) {
        val shape = CircleShape
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            if (lit) listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.20f))
                            else listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.07f))
                        ),
                        shape,
                    )
                    .border(if (lit) 2.dp else 1.dp, if (lit) Color.White else Color.White.copy(alpha = 0.40f), shape)
                    .then(NoFocus)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Notifications,
                    contentDescription = CleanText.t("Reminders", "التذكيرات"),
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (count > 0) {
                Box(
                    modifier = Modifier
                        .offset(x = 4.dp, y = (-4).dp)
                        .size(20.dp)
                        .background(Teal, CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (count > 9) "9+" else count.toString(),
                        color = Color(0xFF0D1117),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }

    @Composable
    private fun Panel(
        layout: Layout,
        noNew: Boolean,
        loading: Boolean,
        today: LocalDate,
        sel: Int,
        col: Int,
        onOpen: (Notice) -> Unit,
        onOpenSchedule: () -> Unit,
        onDismiss: (Notice) -> Unit,
    ) {
        val shape = RoundedCornerShape(18.dp)
        val rows = layout.rows
        Column(
            modifier = Modifier
                .padding(top = 8.dp)
                .widthIn(min = 240.dp, max = 330.dp)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xE6182230), Color(0xD90E141D))), shape)
                .border(
                    1.dp,
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.10f))),
                    shape,
                )
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = CleanText.t("Reminders and new episodes", "التذكيرات والحلقات الجديدة"),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = GlassText,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            if (noNew) {
                Text(
                    text = when {
                        loading && layout.laterRows.isEmpty() -> CleanText.t("Checking your shows…", "جارٍ فحص مسلسلاتك…")
                        layout.laterRows.isEmpty() -> CleanText.t(
                            "Your Schedule is empty. Shows and films in your Library and shows you watch appear here; set reminders in the Schedule.",
                            "جدولك فارغ. تظهر هنا المسلسلات والأفلام في مكتبتك والمسلسلات التي تشاهدها؛ اضبط التذكيرات من الجدول.",
                        )
                        else -> CleanText.t("Nothing new today.", "لا جديد اليوم.")
                    },
                    color = Color(0xFFB4BFCE),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            rows.forEachIndexed { i, notice ->
                if (i == layout.newRows.size && layout.laterRows.isNotEmpty()) {
                    Text(
                        text = CleanText.t("In your Schedule", "في جدولك"),
                        color = Mint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                    )
                }
                NoticeRow(
                    notice = notice,
                    today = today,
                    rowLit = sel == i && col == 0,
                    // One line of the story for new episodes (the owner, December 2026)
                    story = if (i < layout.newRows.size && notice.entry.type == "series") notice.entry.episodeOverview else null,
                    closeLit = sel == i && col == 1,
                    onOpen = { onOpen(notice) },
                    onDismiss = if (layout.hasClose(i)) ({ onDismiss(notice) }) else null,
                )
            }
            ScheduleButton(
                text = if (layout.more > 0) CleanText.t("Open the Schedule · ${layout.more} more", "افتح الجدول · ${layout.more} أخرى")
                else CleanText.t("Open the Schedule", "افتح الجدول"),
                lit = sel == rows.size,
                onClick = onOpenSchedule,
            )
            if (sel >= 0) {
                Text(
                    text = CleanText.t("OK to open · Back to close", "موافق للفتح · رجوع للإغلاق"),
                    color = Color(0xFF8D99AB),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }

    @Composable
    private fun NoticeRow(
        notice: Notice,
        today: LocalDate,
        rowLit: Boolean,
        story: String?,
        closeLit: Boolean,
        onOpen: () -> Unit,
        onDismiss: (() -> Unit)?,
    ) {
        val entry = notice.entry
        val shape = RoundedCornerShape(10.dp)
        // A reminded film that is out stands out (the owner, December 2026): gold glow and border
        val released = notice.atHome
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(
                        when {
                            rowLit && released -> Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.45f), Color.White.copy(alpha = 0.18f)))
                            rowLit -> Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.18f)))
                            released -> Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.32f), Gold.copy(alpha = 0.08f)))
                            else -> Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                        },
                        shape,
                    )
                    .border(
                        if (rowLit) 2.dp else if (released) 1.5.dp else 0.dp,
                        if (rowLit) Color.White else if (released) Gold else Color.Transparent,
                        shape,
                    )
                    .then(NoFocus)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onOpen)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = entry.still ?: entry.backdrop ?: entry.poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 60.dp, height = 34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF1A2129)),
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = (if (notice.reminder) "⏰ " else "") + entry.title,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Episode and day on one line, to keep the list small
                    val line = if (released) CleanText.t("🎬 Released · now at home", "🎬 صدر · متاح الآن للمشاهدة المنزلية")
                    else listOfNotNull(entry.episodeCode, outLine(entry, today)).joinToString(" · ")
                    Text(
                        line,
                        color = if (released) Gold else Mint,
                        fontSize = 10.sp,
                        fontWeight = if (released) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!story.isNullOrBlank()) {
                        Text(story, color = Color(0xFFB4BFCE), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (onDismiss != null) {
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (closeLit) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.06f), CircleShape)
                        .border(if (closeLit) 2.dp else 1.dp, if (closeLit) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
                        .then(NoFocus)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }

    @Composable
    private fun ScheduleButton(text: String, lit: Boolean, onClick: () -> Unit) {
        val shape = RoundedCornerShape(50)
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .clip(shape)
                .background(if (lit) Teal else Color.White.copy(alpha = 0.08f), shape)
                .border(if (lit) 2.dp else 1.dp, if (lit) Color.White else Color.White.copy(alpha = 0.25f), shape)
                .then(NoFocus)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                text = text,
                color = if (lit) Color(0xFF0D1117) else Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    private fun outLine(entry: Entry, today: LocalDate): String {
        val days = CleanStreamScheduleRules.daysUntil(entry.date, today) ?: 0
        val home = entry.kind == CleanStreamScheduleRules.Kind.DIGITAL
        return when {
            days > 0 -> ScheduleText.relative(entry.date, today) ?: ""
            days == 0L && home -> CleanText.t("Out at home today", "متاح للمشاهدة المنزلية اليوم")
            days == 0L && entry.type == "movie" -> CleanText.t("Out today", "يصدر اليوم")
            days == 0L -> CleanText.t("New episode out today", "حلقة جديدة اليوم")
            else -> CleanText.t("Out · ", "صدر · ") + (ScheduleText.relative(entry.date, today) ?: "")
        }
    }

    private val Teal = Color(0xFF3FD0C9)
    private val Mint = Color(0xFF7FE0C8)
    private val Gold = Color(0xFFFFC857)
    private val GlassText = androidx.compose.ui.text.TextStyle(
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 6f)
    )
}
