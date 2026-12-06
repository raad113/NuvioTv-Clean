package com.nuvio.tv.ui.screens.settings

// NuvioTv-Clean: how the settings search matches what the viewer typed (no Android code, tested by
// SettingsSearchMatchTest).

/** Lower case, no accents or Arabic marks, so "Subtítulos" and "subtitulos" match. */
internal fun settingsSearchFold(text: String): String {
    val decomposed = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
    val out = StringBuilder(decomposed.length)
    for (c in decomposed) {
        val type = Character.getType(c)
        if (type == Character.NON_SPACING_MARK.toInt() || c == '\u0640') continue // marks, Arabic tatweel
        out.append(
            when (c) {
                'أ', 'إ', 'آ' -> 'ا'
                'ة' -> 'ه'
                'ى' -> 'ي'
                else -> c
            }
        )
    }
    return out.toString()
}

/**
 * How well [title] matches [query]: 3 = the title starts with it, 2 = a word in the title starts
 * with it, 1 = it appears inside the title, 0 = no match. Every word of the query must match.
 */
internal fun settingsSearchScore(title: String, query: String): Int {
    val words = settingsSearchFold(query).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return 0
    val folded = settingsSearchFold(title)
    // Arabic words also count without "ال" ("ترجمة" finds "الترجمة")
    val titleWords = folded.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        .flatMap { if (it.startsWith("ال") && it.length > 3) listOf(it, it.substring(2)) else listOf(it) }
    var score = 3
    for ((index, word) in words.withIndex()) {
        val wordScore = when {
            index == 0 && folded.startsWith(word) -> 3
            titleWords.any { it.startsWith(word) } -> 2
            folded.contains(word) -> 1
            else -> return 0
        }
        score = minOf(score, wordScore)
    }
    return score
}
