package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanText

/*
 * NuvioTv-Clean: make sure an "Arabic" subtitle really is Arabic.
 *
 * Built-in subtitle tracks (and some add-on files) are sometimes labelled with
 * the wrong language, so with Arabic preferred the player can pick a "Arabic"
 * track that shows French. While the first lines of a playback are shown, the
 * letters are checked: when they are not in Arabic script, the app switches to
 * an Arabic subtitle from the add-ons (and tries the next one if that is wrong
 * too). It stops as soon as the subtitle is verified, when the viewer picks a
 * subtitle in another language themselves, or when no other Arabic one is left.
 */

/** Letters needed before judging, so a name or a sound label does not decide. */
private const val GUARD_MIN_LETTERS = 40
private const val GUARD_MAX_SWITCHES = 3

private fun isArabicLang(code: String?): Boolean = PlayerSubtitleUtils.matchesLanguageCode(code, "ar")

/** Called on each progress tick. */
internal fun PlayerRuntimeController.checkShownSubtitleLanguage() {
    val state = _uiState.value
    if (!isArabicLang(state.subtitleStyle.preferredLanguage)) return
    val key = currentStreamUrl
    if (key != subLangGuardKey) {
        subLangGuardKey = key
        subLangGuardDone = false
        subLangGuardTried.clear()
        resetSubLangCounts()
    }
    if (subLangGuardDone) return
    // The viewer chose a subtitle in another language on purpose: leave it
    val selected = state.selectedAddonSubtitle
    if (selected != null && !isArabicLang(selected.lang)) { subLangGuardDone = true; return }

    val cue = subtitleCueTracker.state.value
    if (!cue.visible || cue.hasBitmap || cue.version == subLangGuardVersion) return
    subLangGuardVersion = cue.version
    for (ch in cue.text) {
        when {
            ch in '؀'..'ۿ' || ch in 'ݐ'..'ݿ' || ch in 'ﭐ'..'﷿' || ch in 'ﹰ'..'﻿' -> subLangGuardArabic++
            ch.isLetter() && ch.code < 0x0250 -> subLangGuardLatin++ // Latin letters (French, English...)
        }
    }
    val total = subLangGuardArabic + subLangGuardLatin
    if (total < GUARD_MIN_LETTERS) return
    if (subLangGuardArabic * 2 >= total) { subLangGuardDone = true; return } // it is Arabic
    if (subLangGuardLatin < subLangGuardArabic * 3) return // unclear yet: keep reading

    // Not Arabic: switch to the next Arabic subtitle from the add-ons
    selected?.url?.let { subLangGuardTried += it }
    val next = state.addonSubtitles.firstOrNull { isArabicLang(it.lang) && it.url !in subLangGuardTried }
    if (next == null || subLangGuardTried.size > GUARD_MAX_SWITCHES) {
        subLangGuardDone = true
        showCleanStreamNotice(important = true, text = CleanText.t(
            "This subtitle is not Arabic, and no other Arabic subtitle was found",
            "هذه الترجمة ليست عربية، ولم توجد ترجمة عربية أخرى",
        ))
        return
    }
    subLangGuardTried += next.url
    resetSubLangCounts()
    selectAddonSubtitle(next)
    showCleanStreamNotice(important = true, text = CleanText.t(
        "The subtitle was not Arabic: switched to an Arabic one",
        "الترجمة لم تكن عربية: تم التبديل إلى ترجمة عربية",
    ))
}

private fun PlayerRuntimeController.resetSubLangCounts() {
    subLangGuardArabic = 0
    subLangGuardLatin = 0
    subLangGuardVersion = -1L
}
