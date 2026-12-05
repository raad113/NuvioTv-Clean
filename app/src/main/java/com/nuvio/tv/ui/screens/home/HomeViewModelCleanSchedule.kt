package com.nuvio.tv.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.cleanstream.CleanStreamFirstRun
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules
import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.ui.screens.schedule.ScheduleText
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate

/*
 * NuvioTv-Clean: the Schedule on Home (the owner's request, December 2026): a
 * "Coming up" row with the followed shows' next episodes and films' release dates
 * (placed after the Nuvio Clean rows), and the reminder card on the day.
 */

internal const val SCHEDULE_ROW_ADDON_ID = "nuvioclean.schedule"
/** The optional "My Library" row (Settings > Nuvio Clean, per profile); its "See all" opens Library. */
const val LIBRARY_ROW_ADDON_ID = "nuvioclean.library"

/** Load the Schedule, and rebuild the rows when it changes or the profile changes. */
internal fun HomeViewModel.observeCleanSchedule() {
    viewModelScope.launch {
        profileManager.activeProfileId.collect {
            cleanExtraRowsShown = false
            cleanSchedule.refresh()
        }
    }
    viewModelScope.launch {
        cleanSchedule.entries.collect { scheduleUpdateCatalogRows() }
    }
    // The "My Library" row: the library, and the setting turned on or off
    viewModelScope.launch {
        // Rebuild Home only when the row would really change (the library is sent again on
        // every sync; rebuilding Home each time could move the focus while moving between rows)
        var shown: List<String>? = null
        libraryRepository.libraryItems.collect { items ->
            cleanLibraryEntries = items
            val now = items.sortedByDescending { it.listedAt }.take(30).map { it.id + "|" + it.poster }
            if (now == shown) return@collect
            shown = now
            if (com.nuvio.tv.core.cleanstream.CleanStreamSettings.current.libraryRow) scheduleUpdateCatalogRows()
        }
    }
    viewModelScope.launch {
        com.nuvio.tv.core.cleanstream.CleanStreamSettings.flow
            .map { it.libraryRow }
            .distinctUntilChanged()
            .collect { scheduleUpdateCatalogRows() }
    }
}

/** "My Library": newest added first, when the profile turned it on. */
internal fun HomeViewModel.cleanLibraryRow(): CatalogRow? {
    if (!com.nuvio.tv.core.cleanstream.CleanStreamSettings.current.libraryRow) return null
    val items = cleanLibraryEntries
        .sortedByDescending { it.listedAt }
        .take(30)
        .map { e ->
            MetaPreview(
                id = e.id,
                type = ContentType.fromString(e.type),
                rawType = e.type,
                name = e.name,
                poster = e.poster,
                posterShape = e.posterShape,
                background = e.background,
                logo = e.logo,
                description = e.description,
                releaseInfo = e.releaseInfo,
                imdbRating = e.imdbRating,
                genres = e.genres,
            )
        }
    if (items.isEmpty()) return null
    return CatalogRow(
        addonId = LIBRARY_ROW_ADDON_ID,
        addonName = "Nuvio Clean",
        addonBaseUrl = "",
        catalogId = "my-library",
        catalogName = CleanText.t("My Library", "مكتبتي"),
        type = ContentType.fromString("movie"),
        rawType = "movie",
        items = items,
        hasMore = false, // never paged; "See all" (30 shown) opens Library
    )
}

/** The "Coming up" row: dated titles from a week ago on, at most 14 (no "See all"). */
internal fun HomeViewModel.cleanScheduleRow(): CatalogRow? {
    val today = LocalDate.now()
    val items = cleanSchedule.entries.value
        .filter { e ->
            val days = CleanStreamScheduleRules.daysUntil(e.date, today)
            (days != null && days >= -7) || e.kind == CleanStreamScheduleRules.Kind.CINEMA
        }
        .take(14)
        .map { e ->
            val code = e.episodeCode
            val rel = ScheduleText.relative(e.date, today)
                ?: CleanText.t("In cinemas", "في السينما")
            MetaPreview(
                id = e.id,
                type = ContentType.fromString(e.type),
                rawType = e.type,
                name = e.title,
                poster = e.poster,
                posterShape = PosterShape.POSTER,
                background = e.backdrop,
                logo = null,
                description = e.overview,
                releaseInfo = listOfNotNull(code, rel).joinToString(" · "),
                imdbRating = null,
                genres = emptyList(),
            )
        }
    if (items.isEmpty()) return null
    return CatalogRow(
        addonId = SCHEDULE_ROW_ADDON_ID,
        addonName = "Nuvio Clean",
        addonBaseUrl = "",
        catalogId = "coming-up",
        catalogName = CleanText.t("Coming up", "قريباً"),
        type = ContentType.fromString("series"),
        rawType = "series",
        items = items,
        hasMore = false,
    )
}

/** Put the "Coming up" and "My Library" rows right after the first run of Nuvio Clean rows (else on top). */
internal fun HomeViewModel.withCleanScheduleRow(rows: List<HomeRow>): List<HomeRow> {
    val added = listOfNotNull(
        runCatching { cleanScheduleRow() }.getOrNull(),
        runCatching { cleanLibraryRow() }.getOrNull(),
    ).map { HomeRow.Catalog(it) }
    if (added.isEmpty()) return rows
    // Placed once Home's rows have loaded: before that the place after the Nuvio Clean rows
    // kept moving as they arrived, and the rows around the focus moved with it
    if (!cleanExtraRowsShown) {
        if (pendingCatalogLoads > 0) {
            // Ask again shortly; Home rebuilds as the last rows arrive anyway
            return rows
        }
        cleanExtraRowsShown = true
    }
    fun isClean(r: HomeRow): Boolean = when (r) {
        is HomeRow.Catalog -> r.row.addonId == CleanStreamFirstRun.ADDON_ID
        is HomeRow.CollectionRow -> r.collection.id.startsWith("cs-") || r.collection.id.startsWith("cleanstream-")
        else -> false
    }
    val first = rows.indexOfFirst(::isClean)
    val at = if (first < 0) 0 else (first until rows.size).firstOrNull { !isClean(rows[it]) } ?: rows.size
    return rows.take(at) + added + rows.drop(at)
}
