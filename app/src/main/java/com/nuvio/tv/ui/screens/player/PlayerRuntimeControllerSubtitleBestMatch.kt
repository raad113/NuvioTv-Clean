package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanText
import com.nuvio.tv.domain.model.Subtitle
import kotlinx.coroutines.launch

/*
 * NuvioTv-Clean: subtitles that fit this copy of the film (the owner's request,
 * December 2026). The subtitle list is sorted best release match first
 * (rankedByRelease). When AutoSync can't match the chosen subtitle, the next best one
 * in the same language is tried (at most two more for one video), and the one that
 * synced is remembered for this film and file, so it is chosen first next time.
 */

private const val PREFS = "clean_stream_subtitles"
private const val MAX_NEXT_TRIES = 2

/** This film and file, for remembering the subtitle that synced. */
private fun PlayerRuntimeController.subtitleMemoryKey(): String? {
    val content = cleanContentKey ?: return null
    val file = currentFilename ?: streamFilenameFromUrl(currentStreamUrl) ?: return null
    return "ok_${content}|${file.take(120)}"
}

private fun Subtitle.memoryId(): String = id.ifBlank { url.substringBefore('?') }

/** The subtitle among [candidates] that synced well for this film and file before, if any. */
internal fun PlayerRuntimeController.rememberedGoodSubtitle(candidates: List<Subtitle>): Subtitle? {
    val key = subtitleMemoryKey() ?: return null
    val saved = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(key, null) ?: return null
    return candidates.firstOrNull { it.memoryId() == saved }
}

/** AutoSync matched the selected subtitle: remember it for this film and file. */
internal fun PlayerRuntimeController.onCleanStreamSubtitleSynced() {
    runCatching {
        val selected = _uiState.value.selectedAddonSubtitle ?: return
        val key = subtitleMemoryKey() ?: return
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit()
            .putString(key, selected.memoryId()).apply()
        cleanDiag("Subtitle: AutoSync matched ${selected.lang} (${selected.id.take(30)}); remembered for this file")
    }
}

/** AutoSync couldn't match the selected subtitle: try the next best one in its language. */
internal fun PlayerRuntimeController.onCleanStreamSubtitleSyncFailed() {
    runCatching {
        val state = _uiState.value
        val selected = state.selectedAddonSubtitle ?: return
        val streamKey = currentStreamUrl
        if (cleanSubTriesStream != streamKey) {
            cleanSubTriesStream = streamKey
            cleanSubTried.clear()
        }
        cleanSubTried += selected.memoryId()
        if (cleanSubTried.size > MAX_NEXT_TRIES) return
        val sameLanguage = state.addonSubtitles.filter { it.lang.equals(selected.lang, ignoreCase = true) }
        val next = rankedByRelease(sameLanguage).firstOrNull { it.memoryId() !in cleanSubTried } ?: return
        cleanDiag("Subtitle: AutoSync couldn't match ${selected.id.take(30)}; trying ${next.id.take(30)}")
        selectAddonSubtitle(next)
        // Sync the new one too (it was shown with its own timing before, December 2026). A
        // moment later, so the run that just failed has finished before the next one starts.
        val streamAtSwitch = currentStreamUrl
        scope.launch {
            kotlinx.coroutines.delay(500L)
            if (currentStreamUrl == streamAtSwitch && _uiState.value.selectedAddonSubtitle?.memoryId() == next.memoryId()) {
                runSelectedAutomaticSubtitleSync(next)
            }
        }
        showCleanStreamNotice(text = CleanText.t(
            "That subtitle didn't fit this version: trying the next best one",
            "تلك الترجمة لا تناسب هذه النسخة: تجربة الترجمة التالية الأنسب",
        ))
    }
}
