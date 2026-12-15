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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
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
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * NuvioTv-Clean: the reminders window (the owner's design, December 2026). A small glass bell
 * in the top right of every screen (not while a film plays) with the number of new items. It
 * lists the Schedule's reminders whose day has come and new episodes of followed shows, for
 * 3 days (`CleanStreamScheduleRules.notices`). It opens by itself for 15 s each time the app
 * comes to the screen (after the opening animation) when there is something to show, and for
 * 10 s when a new item appears while the app is open; then it shrinks back to the bell. It
 * never takes focus by itself. Up from the top of a screen, or the Guide / Info / Bookmark /
 * Notifications key on remotes that have one, goes to the bell; OK opens or closes the list,
 * Back closes it. TMDB gives days, not times, so an item "arrives" when its day comes.
 */
object CleanStreamNoticeBell {
    /** True while the bell is on screen (MainActivity sends the remote keys only then). */
    @Volatile var shown: Boolean = false
        internal set

    private val requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    internal val openRequests: SharedFlow<Unit> = requests

    /** A remote key asked for the window: open it and move focus to it. */
    fun requestOpen(): Boolean {
        if (!shown) return false
        requests.tryEmit(Unit)
        return true
    }

    // 5 s each (the owner, after build 271: 15 s and 10 s were too long)
    const val OPENING_SHOW_MS = 5_000L
    const val NEW_ITEM_SHOW_MS = 5_000L
    private const val MAX_ROWS = 4
    private const val LOAD_WAIT_MS = 30_000L

    @Composable
    fun Host(
        schedule: CleanStreamSchedule,
        profileId: Int,
        hidden: Boolean,
        onOpen: (Entry) -> Unit,
        onOpenSchedule: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val entries by schedule.entries.collectAsState()
        val reminders by schedule.reminders.collectAsState()
        val dismissed by schedule.dismissed.collectAsState()
        val loadedFor by schedule.loadedFor.collectAsState()
        val opens by CleanStreamOpening.opens.collectAsState()
        val openingVisible by CleanStreamOpening.visible.collectAsState()
        var today by remember { mutableStateOf(LocalDate.now()) }
        val notices = remember(entries, reminders, dismissed, today) { schedule.notices(today) }
        val upcoming = remember(entries, reminders, today) { schedule.upcoming(today) }
        val loading by schedule.loading.collectAsState()
        var seen by remember(profileId) { mutableStateOf(schedule.seenKeys()) }
        // Keys already announced in this run (a new one opens the window for 10 s)
        var known by remember(profileId) { mutableStateOf<Set<String>?>(null) }

        var expanded by remember { mutableStateOf(false) }
        // The bell can take focus only after the viewer asked for it (Up from the top, a key),
        // so ordinary moves on the screen never land on it by chance.
        var armed by remember { mutableStateOf(false) }
        var hasFocus by remember { mutableStateOf(false) }
        var focusTick by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        var autoJob by remember { mutableStateOf<Job?>(null) }
        val bellFocus = remember { FocusRequester() }
        val panelFirst = remember { FocusRequester() }
        val focusManager = LocalFocusManager.current
        val visible = !hidden && !openingVisible
        androidx.compose.runtime.SideEffect { shown = visible }

        fun markSeen(list: List<Notice>) {
            if (list.isEmpty()) return
            schedule.markShown(list.map { it.entry })
            seen = seen + list.map { it.key }
        }
        fun showFor(ms: Long) {
            expanded = true
            autoJob?.cancel()
            autoJob = scope.launch {
                delay(ms)
                if (!hasFocus) expanded = false
            }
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

        // Each time the app comes to the screen (and when the profile changes): open for 15 s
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
            while (CleanStreamOpening.visible.value || !shown) delay(300L)
            showFor(OPENING_SHOW_MS)
        }

        // Something new while the app is open: open for 10 s (waits until a film stops)
        LaunchedEffect(notices, visible, loadedFor) {
            val before = known ?: return@LaunchedEffect
            val fresh = notices.filter { it.key !in before }
            if (fresh.isEmpty() || !visible) return@LaunchedEffect
            known = before + fresh.map { it.key }
            if (!expanded) showFor(NEW_ITEM_SHOW_MS)
        }

        // While open, everything listed counts as seen
        LaunchedEffect(expanded, notices) {
            if (expanded) markSeen(notices.filter { it.key !in seen })
        }

        // Remote keys (Guide, Info...) open the window and focus the bell
        LaunchedEffect(Unit) {
            openRequests.collect {
                expanded = true
                autoJob?.cancel()
                focusTick++
            }
        }
        // Up from the top of a screen: focus the bell only (OK then opens the list)
        LaunchedEffect(Unit) { focusRequests.collect { focusTick++ } }
        LaunchedEffect(hidden) { if (hidden) expanded = false }
        LaunchedEffect(focusTick) {
            if (focusTick == 0) return@LaunchedEffect
            armed = true
            withFrameNanos { }
            runCatching { bellFocus.requestFocus() }
        }

        if (!visible) return

        val unseen = notices.count { it.key !in seen }
        Column(
            modifier = modifier
                .onFocusChanged {
                    hasFocus = it.hasFocus
                    if (!it.hasFocus) {
                        armed = false
                    } else {
                        autoJob?.cancel()
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Back && expanded && hasFocus) {
                        if (event.type == KeyEventType.KeyUp) {
                            expanded = false
                            runCatching { bellFocus.requestFocus() }
                        }
                        true
                    } else false
                },
            horizontalAlignment = Alignment.End,
        ) {
            Bell(
                count = unseen,
                armed = armed,
                modifier = Modifier
                    .focusRequester(bellFocus)
                    // Down from the bell goes into the list, never to the screen behind it
                    .focusProperties {
                        if (expanded) {
                            down = panelFirst
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        // Back on the closed bell returns to the screen
                        if (event.key == Key.Back && !expanded) {
                            if (event.type == KeyEventType.KeyUp) focusManager.moveFocus(FocusDirection.Down)
                            true
                        } else false
                    },
                onClick = {
                    autoJob?.cancel()
                    expanded = !expanded
                },
            )
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                Panel(
                    notices = notices,
                    upcoming = upcoming,
                    loading = loading || loadedFor != profileId,
                    today = today,
                    armed = armed,
                    bellFocus = bellFocus,
                    firstFocus = panelFirst,
                    onOpen = { notice ->
                        expanded = false
                        onOpen(notice.entry)
                    },
                    onOpenSchedule = {
                        expanded = false
                        onOpenSchedule()
                    },
                    onDismiss = { notice ->
                        schedule.dismiss(notice)
                        if (notices.size <= 1) runCatching { bellFocus.requestFocus() }
                    },
                )
            }
        }
    }

    /** Called by the screen's own Up handling when Up has nowhere else to go. */
    internal fun focusFromTop(): Boolean = requestOpenFocusOnly()

    private val focusOnly = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    internal val focusRequests: SharedFlow<Unit> = focusOnly
    private fun requestOpenFocusOnly(): Boolean {
        if (!shown) return false
        focusOnly.tryEmit(Unit)
        return true
    }

    @Composable
    private fun Bell(count: Int, armed: Boolean, modifier: Modifier, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val shape = CircleShape
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                modifier = modifier
                    .size(40.dp)
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            if (focused) listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.20f))
                            else listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.07f))
                        ),
                        shape,
                    )
                    .border(
                        if (focused) 2.dp else 1.dp,
                        if (focused) Color.White else Color.White.copy(alpha = 0.40f),
                        shape,
                    )
                    .focusProperties { canFocus = armed }
                    .onFocusChanged { focused = it.isFocused }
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
        notices: List<Notice>,
        upcoming: List<Notice>,
        loading: Boolean,
        today: LocalDate,
        armed: Boolean,
        bellFocus: FocusRequester,
        firstFocus: FocusRequester,
        onOpen: (Notice) -> Unit,
        onOpenSchedule: () -> Unit,
        onDismiss: (Notice) -> Unit,
    ) {
        val room = if (notices.isEmpty()) MAX_ROWS else (MAX_ROWS - notices.size).coerceIn(0, 2)
        val newRows = notices.take(MAX_ROWS)
        val laterRows = if (room > 0) upcoming.take(room) else emptyList()
        val rows = newRows + laterRows
        val n = rows.size
        // Every move inside the list is set by hand: the screen's rows lie behind the list, and
        // the usual focus search had jumped to them (the owner, build 271).
        val opens = remember(n) { List(n) { FocusRequester() } }
        val closes = remember(n) { List(n) { FocusRequester() } }
        val scheduleFocus = remember { FocusRequester() }
        fun openOf(i: Int) = if (i == 0) firstFocus else opens[i]
        fun hasClose(i: Int) = i < newRows.size
        fun moveOf(i: Int, close: Boolean) = if (close && hasClose(i)) closes[i] else openOf(i)
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .padding(top = 8.dp)
                .widthIn(min = 240.dp, max = 330.dp)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xE6182230), Color(0xD90E141D))
                    ),
                    shape,
                )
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
            if (notices.isEmpty()) {
                Text(
                    text = when {
                        loading && upcoming.isEmpty() -> CleanText.t("Checking your shows…", "جارٍ فحص مسلسلاتك…")
                        upcoming.isEmpty() -> CleanText.t(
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
                if (i == newRows.size && laterRows.isNotEmpty()) {
                    Text(
                        text = CleanText.t("In your Schedule", "في جدولك"),
                        color = Mint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                    )
                }
                val up = if (i == 0) bellFocus else null
                val down = if (i == n - 1) scheduleFocus else null
                NoticeRow(
                    notice = notice,
                    today = today,
                    armed = armed,
                    openFocus = openOf(i),
                    openMoves = Moves(
                        up = up ?: openOf(i - 1),
                        down = down ?: openOf(i + 1),
                        left = FocusRequester.Cancel,
                        right = if (hasClose(i)) closes[i] else FocusRequester.Cancel,
                    ),
                    closeFocus = closes[i],
                    closeMoves = Moves(
                        up = up ?: moveOf(i - 1, close = true),
                        down = down ?: moveOf(i + 1, close = true),
                        left = openOf(i),
                        right = FocusRequester.Cancel,
                    ),
                    onOpen = { onOpen(notice) },
                    onDismiss = if (hasClose(i)) ({ onDismiss(notice) }) else null,
                )
            }
            val hidden = (notices.size - newRows.size) + (upcoming.size - laterRows.size)
            ScheduleButton(
                text = if (hidden > 0) CleanText.t("Open the Schedule · $hidden more", "افتح الجدول · $hidden أخرى")
                else CleanText.t("Open the Schedule", "افتح الجدول"),
                armed = armed,
                focus = if (n == 0) firstFocus else scheduleFocus,
                moves = Moves(
                    up = if (n == 0) bellFocus else openOf(n - 1),
                    down = FocusRequester.Cancel,
                    left = FocusRequester.Cancel,
                    right = FocusRequester.Cancel,
                ),
                onClick = onOpenSchedule,
            )
        }
    }

    /** Where each remote arrow goes from one item of the list. */
    private class Moves(val up: FocusRequester, val down: FocusRequester, val left: FocusRequester, val right: FocusRequester)

    private fun Modifier.moves(armed: Boolean, m: Moves) = focusProperties {
        canFocus = armed
        up = m.up
        down = m.down
        left = m.left
        right = m.right
    }

    @Composable
    private fun NoticeRow(
        notice: Notice,
        today: LocalDate,
        armed: Boolean,
        openFocus: FocusRequester,
        openMoves: Moves,
        closeFocus: FocusRequester,
        closeMoves: Moves,
        onOpen: () -> Unit,
        onDismiss: (() -> Unit)?,
    ) {
        val entry = notice.entry
        var focused by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(10.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, shape)
                    .border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
                    .focusRequester(openFocus)
                    .moves(armed, openMoves)
                    .onFocusChanged { focused = it.isFocused }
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
                    val line = listOfNotNull(entry.episodeCode, outLine(entry, today)).joinToString(" · ")
                    Text(line, color = Mint, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onDismiss != null) {
                Spacer(Modifier.width(4.dp))
                DismissButton(armed = armed, focus = closeFocus, moves = closeMoves, onClick = onDismiss)
            }
        }
    }

    @Composable
    private fun ScheduleButton(text: String, armed: Boolean, focus: FocusRequester, moves: Moves, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(50)
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .clip(shape)
                .background(if (focused) Teal else Color.White.copy(alpha = 0.08f), shape)
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.25f), shape)
                .focusRequester(focus)
                .moves(armed, moves)
                .onFocusChanged { focused = it.isFocused }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                text = text,
                color = if (focused) Color(0xFF0D1117) else Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    @Composable
    private fun DismissButton(armed: Boolean, focus: FocusRequester, moves: Moves, onClick: () -> Unit) {
        var focused by remember { mutableStateOf(false) }
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(if (focused) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.06f), CircleShape)
                .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
                .focusRequester(focus)
                .moves(armed, moves)
                .onFocusChanged { focused = it.isFocused }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", color = Color.White, fontSize = 12.sp)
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
    private val GlassText = androidx.compose.ui.text.TextStyle(
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 6f)
    )
}
