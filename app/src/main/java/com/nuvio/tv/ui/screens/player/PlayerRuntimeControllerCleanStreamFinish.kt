package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanStreamEditing
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.cleanstream.CleanText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update

/*
 * NuvioTv-Clean: an editor's film stays out of the Nuvio Clean rows while it is being
 * marked (CleanStreamEditing). The owner's rule (December 2026): when the editor
 * reaches 90 % of such a film, a card asks "Finished marking this film?" (Done /
 * Still working); with no answer, reaching 95 % counts as finished. "Still working"
 * keeps it out of the rows (nothing happens at 95 % then).
 */

private const val ASK_AT = 0.90
private const val FINISH_AT = 0.95
private const val ASK_SHOW_MS = 20_000L

/** Called on each progress tick (editors only). */
internal fun PlayerRuntimeController.checkCleanStreamFinish(positionMs: Long) {
    if (CleanStreamSettings.current.editorKey.isBlank()) return
    val key = cleanContentKey ?: return
    // Load the list once per film
    if (cleanFinishLoadedKey != key) {
        cleanFinishLoadedKey = key
        launchCleanStream("cleanstream editing list") { CleanStreamEditing.refresh(context) }
        return
    }
    if (!CleanStreamEditing.isStillMarking(key)) return
    val duration = currentPlaybackDurationMs().takeIf { it > 60_000L } ?: return
    val share = positionMs.toDouble() / duration
    // An episode is part of a show: the show is finished only when the editor says so
    // (finishing one episode by itself would put the whole show in the rows)
    val isEpisode = key.contains(':')
    when {
        !isEpisode && share >= FINISH_AT && cleanFinishDeclinedKey != key && cleanFinishDoneKey != key -> finishCleanStreamMarking(key, auto = true)
        // Episodes: asked only on the show's last episode (the owner's choice): no next
        // episode, or the next one hasn't come out yet
        isEpisode && !isLastCleanStreamEpisode() -> Unit
        share >= ASK_AT && (isEpisode || share < FINISH_AT) && cleanFinishAskedKey != key -> {
            cleanFinishAskedKey = key
            _uiState.update { it.copy(cleanFinishAskShown = true, cleanFinishAskForShow = isEpisode) }
            cleanFinishAskJob?.cancel()
            cleanFinishAskJob = launchCleanStream("cleanstream finish ask") {
                // The show's last episode: the only chance to answer, so it stays a minute
                delay(if (isEpisode) 60_000L else ASK_SHOW_MS)
                _uiState.update { it.copy(cleanFinishAskShown = false) }
            }
        }
    }
}

/**
 * The editor's answer on the card: [done] true = finished, false = still working,
 * null = closed with Back (no answer: 95 % still finishes it).
 */
internal fun PlayerRuntimeController.answerCleanStreamFinish(done: Boolean?) {
    cleanFinishAskJob?.cancel()
    _uiState.update { it.copy(cleanFinishAskShown = false) }
    val key = cleanContentKey ?: return
    if (done == null) return
    if (done) {
        finishCleanStreamMarking(key, auto = false)
    } else {
        cleanFinishDeclinedKey = key
        showCleanStreamNotice(CleanText.t("Still kept out of the rows", "ما زال مخفياً من القوائم"))
    }
}

private fun PlayerRuntimeController.finishCleanStreamMarking(key: String, auto: Boolean) {
    cleanFinishDoneKey = key
    cleanFinishAskJob?.cancel()
    _uiState.update { it.copy(cleanFinishAskShown = false) }
    launchCleanStream("cleanstream finish marking") {
        val ok = CleanStreamEditing.set(context, key, stillMarking = false)
        showCleanStreamNotice(
            important = true,
            text = when {
                !ok -> CleanText.t("Could not save. Check the connection and your editor key.", "تعذر الحفظ. تحقق من الاتصال ومفتاح المحرر.")
                auto -> CleanText.t("Marking finished: this film now appears in the Nuvio Clean rows", "انتهى التحديد: يظهر هذا الفيلم الآن في قوائم نوفيو كلين")
                key.contains(':') -> CleanText.t("Finished: this show now appears in the Nuvio Clean rows", "تم: يظهر هذا المسلسل الآن في قوائم نوفيو كلين")
                else -> CleanText.t("Finished: this film now appears in the Nuvio Clean rows", "تم: يظهر هذا الفيلم الآن في قوائم نوفيو كلين")
            },
        )
        if (!ok) cleanFinishDoneKey = null
    }
}

/** True on the last episode out so far (needs the next-episode lookup to have finished). */
private fun PlayerRuntimeController.isLastCleanStreamEpisode(): Boolean {
    val state = _uiState.value
    if (!state.isNextEpisodeMetadataResolved) return false
    val next = state.nextEpisode ?: return true
    return !next.hasAired
}
