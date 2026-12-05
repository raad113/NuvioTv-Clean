package com.nuvio.tv.ui.screens.home

import android.content.Context
import com.nuvio.tv.core.cleanstream.CleanStreamFirstRun
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.stableKey
import com.nuvio.tv.domain.model.legacyKey

/*
 * NuvioTv-Clean: Nuvio Clean rows keep their place while Home loads (December 2026: the
 * owner's idea). Other rows get a grey "loading" row in their place as soon as Home knows
 * them; the Nuvio Clean rows sometimes arrived later (their add-on is refreshed from the
 * server at each start), appeared above the others and pushed them down, so the focus
 * "slid back". Home now remembers which Nuvio Clean rows it showed last time, per
 * profile, and shows the same kind of loading row for each one still missing while
 * Home loads. When the real row arrives it takes that row's place without moving
 * anything. Once loading has finished, missing rows are dropped and the list is saved.
 * "Coming up" and "My Library" are kept the same way: their loading row stays until the
 * Schedule (or the library) has loaded, then the real row takes its place.
 */

private const val PREFS = "cleanstream_home_rows"
private const val SEP = "\u001F"

private data class ReservedCleanRow(
    val catalogKey: String,
    val stableKey: String,
    val addonId: String,
    val addonName: String,
    val addonBaseUrl: String,
    val catalogId: String,
    val catalogName: String,
    val apiType: String,
    val displayTitle: String,
) {
    fun encode() = listOf(catalogKey, stableKey, addonId, addonName, addonBaseUrl, catalogId, catalogName, apiType, displayTitle)
        .joinToString(SEP) { it.replace(SEP, " ").replace('\n', ' ') }

    fun toPlaceholder() = HomeRow.PlaceholderCatalog(
        catalogKey = catalogKey,
        stableCatalogKey = stableKey,
        addonId = addonId,
        addonName = addonName,
        addonBaseUrl = addonBaseUrl,
        catalogId = catalogId,
        catalogName = catalogName,
        apiType = apiType,
        displayTitle = displayTitle,
    )

    companion object {
        fun decode(line: String): ReservedCleanRow? {
            val p = line.split(SEP)
            if (p.size != 9) return null
            return ReservedCleanRow(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], p[8])
        }
    }
}

/** Rows kept in place: the Nuvio Clean add-on's rows, "Coming up" and "My Library". */
private fun isReservedAddon(addonId: String) =
    addonId == CleanStreamFirstRun.ADDON_ID || addonId == SCHEDULE_ROW_ADDON_ID || addonId == LIBRARY_ROW_ADDON_ID

private fun HomeRow.cleanCatalogKey(): String? = when (this) {
    is HomeRow.Catalog -> row.legacyKey().takeIf { isReservedAddon(row.addonId) }
    is HomeRow.PlaceholderCatalog -> catalogKey.takeIf { isReservedAddon(addonId) }
    else -> null
}

private fun HomeRow.toReserved(): ReservedCleanRow? = when (this) {
    is HomeRow.Catalog -> if (!isReservedAddon(row.addonId)) null else ReservedCleanRow(
        catalogKey = row.legacyKey(),
        stableKey = row.stableKey(),
        addonId = row.addonId,
        addonName = row.addonName,
        addonBaseUrl = row.addonBaseUrl,
        catalogId = row.catalogId,
        catalogName = row.catalogName,
        apiType = row.apiType,
        displayTitle = row.catalogName,
    )
    is HomeRow.PlaceholderCatalog -> if (!isReservedAddon(addonId)) null else ReservedCleanRow(
        catalogKey, stableCatalogKey, addonId, addonName, addonBaseUrl, catalogId, catalogName, apiType, displayTitle
    )
    else -> null
}

internal fun HomeViewModel.withReservedCleanRows(rows: List<HomeRow>): List<HomeRow> = runCatching {
    if (_uiState.value.homeLayout != HomeLayout.MODERN) return rows
    val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val prefKey = "rows_${profileManager.activeProfileId.value}"
    val catalogsLoading = catalogsLoadInProgress || pendingCatalogLoads > 0
    // "Coming up" waits for the Schedule, "My Library" for the library; the add-on rows for Home
    val scheduleLoading = !cleanScheduleReady()
    val libraryLoading = !cleanLibraryLoaded
    fun stillLoading(addonId: String) = when (addonId) {
        SCHEDULE_ROW_ADDON_ID -> catalogsLoading || scheduleLoading
        LIBRARY_ROW_ADDON_ID -> catalogsLoading || libraryLoading
        else -> catalogsLoading
    }
    if (!catalogsLoading && !scheduleLoading && !libraryLoading) {
        // Loading done: remember what is shown now for the next start
        val shown = rows.mapNotNull { it.toReserved() }
        if (shown.isNotEmpty()) prefs.edit().putString(prefKey, shown.joinToString("\n") { it.encode() }).apply()
        return rows
    }
    val remembered = prefs.getString(prefKey, null).orEmpty().lineSequence()
        .mapNotNull { ReservedCleanRow.decode(it) }.toList()
    if (remembered.isEmpty()) return rows
    val present = rows.mapNotNull { it.cleanCatalogKey() }.toSet()
    // A row whose source has finished loading and is still missing is not coming: no place for it
    val missing = remembered.filter { it.catalogKey !in present && stillLoading(it.addonId) }
    if (missing.isEmpty()) return rows
    val missingKeys = missing.map { it.catalogKey }.toSet()

    // Put each missing row where it was last time: after the remembered row before it
    // that is on screen, else where the Nuvio Clean rows start (or at the top).
    val result = rows.toMutableList()
    remembered.forEachIndexed { i, row ->
        if (row.catalogKey !in missingKeys) return@forEachIndexed
        val before = remembered.subList(0, i).map { it.catalogKey }.toSet()
        val anchor = result.indexOfLast { it.cleanCatalogKey() in before }
        val at = if (anchor >= 0) anchor + 1 else {
            val firstClean = result.indexOfFirst { it.cleanCatalogKey() != null }
            if (firstClean >= 0) firstClean else 0
        }
        result.add(at, row.toPlaceholder())
    }
    result
}.getOrDefault(rows)
