package com.nuvio.tv.ui.screens.settings

import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * NuvioTv-Clean: settings search (the owner's request, December 2026). The Search page in the
 * Settings menu lists matching settings as the viewer types, each with its page and section;
 * choosing one opens that page, opens the section the row is in and moves to the row.
 */
internal enum class SettingsSearchMode { ANY, FULL, ESSENTIAL }

/** One settings row: its title, its page and the section or group it sits in. */
internal class SettingsSearchEntry(
    val category: SettingsCategory,
    @StringRes val titleRes: Int = 0,
    val en: String? = null,
    val ar: String? = null,
    @StringRes val sectionRes: Int = 0,
    val mode: SettingsSearchMode = SettingsSearchMode.ANY,
    /** A Nuvio Reshaped group: shown in its own page, or under "Nuvio Reshaped" in Essential mode. */
    val group: String? = null,
    /** On a page opened from the Integrations page: the search moves to that page's row. */
    @StringRes val viaRes: Int = 0,
    val viaText: String? = null,
)

/** A search result as shown: texts already in the app's language. */
internal data class SettingsSearchHit(
    val title: String,
    val category: SettingsCategory,
    val section: String?,
    val via: String?,
)

/** What the search asked the settings pages to show: the row to move to and the section to open. */
internal object SettingsSearchJump {
    var target by mutableStateOf<String?>(null)
        private set
    var section by mutableStateOf<String?>(null)
        private set
    /** Rows wait for this time before taking focus, so the page's own first focus comes first. */
    var focusAfterMs = 0L
        private set

    fun start(target: String, section: String?) {
        focusAfterMs = android.os.SystemClock.uptimeMillis() + JUMP_FOCUS_DELAY_MS
        this.section = section
        this.target = target
    }

    fun done() {
        target = null
        section = null
    }

    fun isTarget(title: String): Boolean = target != null && target == title
}

private const val JUMP_FOCUS_DELAY_MS = 450L
private const val JUMP_GIVE_UP_MS = 6_000L

/** The index entries as texts in the app's language, without rows hidden in this mode. */
@Composable
private fun rememberSettingsSearchHits(
    visibleCategories: List<SettingsCategory>,
    isEssentialMode: Boolean,
): List<SettingsSearchHit> {
    val context = LocalContext.current
    val arabic = CleanText.arabic
    return remember(visibleCategories, isEssentialMode, arabic) {
        val resources = context.resources
        fun text(@StringRes res: Int): String? =
            if (res == 0) null else runCatching { resources.getString(res) }.getOrNull()
        SETTINGS_SEARCH_INDEX.mapNotNull { entry ->
            when (entry.mode) {
                SettingsSearchMode.FULL -> if (isEssentialMode) return@mapNotNull null
                SettingsSearchMode.ESSENTIAL -> if (!isEssentialMode) return@mapNotNull null
                SettingsSearchMode.ANY -> Unit
            }
            val category = if (entry.group != null && isEssentialMode) SettingsCategory.NUVIO_RESHAPED else entry.category
            if (category !in visibleCategories) return@mapNotNull null
            val title = text(entry.titleRes)
                ?: (if (arabic && entry.ar != null) entry.ar else entry.en)
                ?: return@mapNotNull null
            SettingsSearchHit(
                title = title,
                category = category,
                section = text(entry.sectionRes),
                via = text(entry.viaRes) ?: entry.viaText,
            )
        }.distinct()
    }
}

/** The Search page: a box to type in and the matching settings under it. */
@Composable
internal fun SettingsSearchContent(
    visibleCategories: List<SettingsCategory>,
    isEssentialMode: Boolean,
    categoryTitle: @Composable (SettingsCategory) -> String,
    onOpen: (SettingsSearchHit) -> Unit,
    initialFocusRequester: FocusRequester?,
) {
    val hits = rememberSettingsSearchHits(visibleCategories, isEssentialMode)
    var query by rememberSaveable { mutableStateOf("") }
    val results = remember(hits, query) {
        if (query.isBlank()) emptyList()
        else hits.map { it to settingsSearchScore(it.title, query) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<SettingsSearchHit, Int>> { it.second }.thenBy { it.first.title.length })
            .map { it.first }
            .take(60)
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldFocus = initialFocusRequester ?: remember { FocusRequester() }
    val firstResultFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsDetailHeader(
            title = CleanText.t("Search settings", "البحث في الإعدادات"),
            subtitle = CleanText.t(
                "Type the start of a setting's name. Choose a result to go straight to it",
                "اكتب بداية اسم الإعداد، ثم اختر نتيجة للانتقال إليه مباشرة",
            )
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocus)
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && results.isNotEmpty()) {
                        if (native.action == KeyEvent.ACTION_DOWN) {
                            keyboard?.hide()
                            runCatching { firstResultFocus.requestFocus() }
                        }
                        true
                    } else {
                        false
                    }
                },
            keyboardOptions = KeyboardOptions.Default.copy(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSearch = {
                keyboard?.hide()
                if (results.isNotEmpty()) runCatching { firstResultFocus.requestFocus() }
            }),
            shape = RoundedCornerShape(NuvioTheme.radii.md),
            leadingIcon = { androidx.compose.material3.Icon(Icons.Default.Search, contentDescription = null, tint = NuvioTheme.colors.TextSecondary) },
            placeholder = {
                Text(
                    text = CleanText.t("For example: subtitle, sound, poster", "مثلاً: ترجمة، صوت، ملصق"),
                    color = NuvioTheme.colors.TextTertiary
                )
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = NuvioTheme.colors.BackgroundCard,
                unfocusedContainerColor = NuvioTheme.colors.BackgroundCard,
                focusedIndicatorColor = NuvioTheme.colors.FocusRing,
                unfocusedIndicatorColor = NuvioTheme.colors.Border,
                focusedTextColor = NuvioTheme.colors.TextPrimary,
                unfocusedTextColor = NuvioTheme.colors.TextPrimary,
                cursorColor = NuvioTheme.colors.FocusRing
            )
        )
        SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (query.isNotBlank() && results.isEmpty()) {
                    Text(
                        text = CleanText.t("No setting starts with \"$query\"", "لا يوجد إعداد يبدأ بـ «$query»"),
                        color = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(results, key = { index, hit -> "$index ${hit.title} ${hit.category} ${hit.section}" }) { index, hit ->
                        val where = listOfNotNull(categoryTitle(hit.category), hit.via, hit.section).joinToString(" › ")
                        SettingsActionRow(
                            title = hit.title,
                            subtitle = where,
                            onClick = { onOpen(hit) },
                            searchable = false,
                            modifier = if (index == 0) Modifier.focusRequester(firstResultFocus) else Modifier
                        )
                    }
                }
                // No scroll arrows here: their page-scrolling twin is for the settings pages
            }
        }
    }
}

/**
 * Moves focus to this row when the search chose it. Every settings row calls it with its title;
 * rows that are not the target do nothing.
 */
@Composable
internal fun settingsSearchFocus(title: String): Modifier {
    val isTarget = SettingsSearchJump.isTarget(title)
    if (!isTarget) return Modifier
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        val wait = SettingsSearchJump.focusAfterMs - android.os.SystemClock.uptimeMillis()
        if (wait > 0) delay(wait)
        // The row may not be laid out yet: ask once a frame for a short while
        repeat(30) {
            if (runCatching { requester.requestFocus() }.getOrDefault(false)) {
                SettingsSearchJump.done()
                return@LaunchedEffect
            }
            delay(32)
        }
        SettingsSearchJump.done()
    }
    return Modifier.focusRequester(requester)
}

/** Opens a collapsible section or group (by its title) when the search's row is inside it. */
@Composable
internal fun SettingsSearchOpenSection(title: String, expanded: Boolean, open: () -> Unit) {
    val wanted = SettingsSearchJump.target != null && SettingsSearchJump.section == title
    if (wanted && !expanded) {
        LaunchedEffect(title) { open() }
    }
}

/**
 * For a page whose rows are in a lazy list: rows far down are not built until scrolled to, so
 * the search scrolls down a screen at a time until the row it wants appears (and takes focus).
 */
@Composable
internal fun SettingsSearchAutoScroll(listState: LazyListState) {
    val target = SettingsSearchJump.target ?: return
    LaunchedEffect(target, listState) {
        val giveUpAt = android.os.SystemClock.uptimeMillis() + JUMP_GIVE_UP_MS
        val wait = SettingsSearchJump.focusAfterMs - android.os.SystemClock.uptimeMillis()
        if (wait > 0) delay(wait)
        runCatching { listState.scrollToItem(0) }
        delay(120)
        while (SettingsSearchJump.target == target && android.os.SystemClock.uptimeMillis() < giveUpAt) {
            if (!listState.canScrollForward) {
                delay(400) // a section may still be opening
                if (!listState.canScrollForward) break
            }
            val step = (listState.layoutInfo.viewportSize.height * 0.7f).coerceAtLeast(200f)
            runCatching { listState.scrollBy(step) }
            delay(120)
        }
        // Not found on this page (hidden right now): stop looking
        delay(600)
        if (SettingsSearchJump.target == target) SettingsSearchJump.done()
    }
}
