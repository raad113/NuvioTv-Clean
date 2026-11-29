package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.WatchProgress
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update

/*
 * NuvioTv-Clean: when a film or episode resumes where it was left, a small
 * card offers "Continue" (the default) or "Start over" for a few seconds.
 */

private const val RESUME_OFFER_SHOW_MS = 12_000L

/** Called when saved progress is found and playback is about to resume from it. */
internal fun PlayerRuntimeController.offerCleanStreamStartOver(saved: WatchProgress) {
    cleanResumeOfferJob?.cancel()
    _uiState.update { it.copy(cleanResumeOfferShown = true, cleanResumeOffer = saved.position.takeIf { p -> p > 0L }) }
    cleanResumeOfferJob = launchCleanStream("cleanstream resume offer") {
        delay(RESUME_OFFER_SHOW_MS)
        _uiState.update { it.copy(cleanResumeOfferShown = false) }
    }
}

/** "Start over" (true) goes back to the beginning; "Continue" (false) just closes the card. */
internal fun PlayerRuntimeController.answerCleanStreamStartOver(startOver: Boolean) {
    cleanResumeOfferJob?.cancel()
    _uiState.update { it.copy(cleanResumeOfferShown = false) }
    if (!startOver) return
    // Not resumed yet: make sure it does not jump there afterwards
    pendingResumeProgress = null
    _uiState.update { it.copy(pendingSeekPosition = null) }
    seekPlaybackTo(0L, androidx.media3.exoplayer.SeekParameters.EXACT, exact = true)
    scheduleProgressSyncAfterSeek()
}
