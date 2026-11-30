package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.cleanstream.CleanText

/*
 * NuvioTv-Clean: make sure an "Arabic" subtitle really is Arabic.
 *
 * Built-in subtitle tracks (and some add-on files) are sometimes labelled with
 * the wrong language, so with Arabic preferred the player can pick a "Arabic"
 * track that shows French. While the first lines of a playback are shown, the
 * letters of a BUILT-IN track are checked (formatting codes left out): when they
 * are clearly not Arabic script, the app switches ONCE to the first Arabic
 * subtitle from the add-ons. Add-on subtitles are never switched between, since
 * a switch can reload the video and makes the subtitle sync run again.
 */

/** Letters needed before judging, so a name or a sound label does not decide. */
private const val GUARD_MIN_LETTERS = 60

/** Formatting codes such as <font color=...>, {\an8} or [music]: not dialogue. */
private val MARKUP = Regex("<[^>]*>|\\{[^}]*\\}|\\[[^\\]]*\\]|\\([^)]*\\)")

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
    // Only built-in tracks are checked; an add-on subtitle (chosen by the viewer or
    // by Nuvio) is left alone, so the video is never reloaded over and over
    val selected = state.selectedAddonSubtitle
    if (selected != null) { subLangGuardDone = true; return }

    val cue = subtitleCueTracker.state.value
    if (!cue.visible || cue.hasBitmap || cue.version == subLangGuardVersion) return
    subLangGuardVersion = cue.version
    for (ch in cue.text.replace(MARKUP, " ")) {
        when {
            ch in '؀'..'ۿ' || ch in 'ݐ'..'ݿ' || ch in 'ﭐ'..'﷿' || ch in 'ﹰ'..'﻿' -> subLangGuardArabic++
            ch.isLetter() && ch.code < 0x0250 -> subLangGuardLatin++ // Latin letters (French, English...)
        }
    }
    val total = subLangGuardArabic + subLangGuardLatin
    if (total < GUARD_MIN_LETTERS) return
    if (subLangGuardArabic * 2 >= total) { subLangGuardDone = true; return } // it is Arabic
    if (subLangGuardLatin < subLangGuardArabic * 3) return // unclear yet: keep reading

    // Clearly not Arabic: switch once to the first Arabic subtitle from the add-ons
    if (subLangGuardArabic > 0 && subLangGuardLatin < subLangGuardArabic * 6) return
    subLangGuardDone = true
    val next = releaseMatchedSubtitle(state.addonSubtitles.filter { isArabicLang(it.lang) })
    if (next == null) {
        showCleanStreamNotice(important = true, text = CleanText.t(
            "This subtitle is not Arabic, and no other Arabic subtitle was found",
            "هذه الترجمة ليست عربية، ولم توجد ترجمة عربية أخرى",
        ))
        return
    }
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
