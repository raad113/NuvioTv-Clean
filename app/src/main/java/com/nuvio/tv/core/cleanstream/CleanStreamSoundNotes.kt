package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: possible intimate scenes in a hearing-impaired subtitle.
 *
 * Subtitles for deaf and hard-of-hearing viewers describe sounds in brackets,
 * e.g. [kissing], (moaning) or [BED CREAKING]. Several such notes close
 * together suggest a kissing or sex scene. These are only HINTS for an
 * editor to check on the admin page: the app never skips because of them,
 * since the same words are also used elsewhere ([moaning] of the injured,
 * [breathing hard] while running).
 *
 * Kept free of Android so it can be unit-tested.
 */
object CleanStreamSoundNotes {

    data class Note(val timeMs: Long, val text: String)
    data class Hint(val startMs: Long, val endMs: Long, val kind: String, val notes: List<String>)

    /** A subtitle with fewer sound notes than this is not a hearing-impaired one. */
    const val MIN_NOTES_FOR_SDH = 25

    private val NOTE = Regex("[\\[(]([^\\[\\]()]{2,60})[\\])]")
    private val KISS = Regex("\\b(kiss|kisses|kissing|kissed|smooch\\w*)\\b")
    private val KISS_HARMLESS = Regex("\\b(hand|hands|cheek|forehead|head|goodbye|good night|baby|air)\\b")
    private val SEX = Regex("\\b(moan\\w*|sexual\\w*|making love|lovemaking|orgasm\\w*|bed (creak|squeak)\\w*|bedsprings?|thrust\\w*|climax\\w*|sex)\\b")
    private val SUPPORT = Regex("\\b(pant\\w*|breathing (heavily|hard)|heavy breathing|gasp\\w*|sigh\\w*|grunt\\w*|groan\\w*|undress\\w*|unzip\\w*|zipper|clothes rustl\\w*|giggl\\w*)\\b")

    /** Words that put a note somewhere else (a ship, a crowd, pain, animals...). */
    private val ELSEWHERE = Regex("\\b(metal|ship|engine|crowd|scattered|pain|distance|dog|horse|cat|crying|sobbing|wounded|injured|dying|effort|strain\\w*|running|monster|creature|zombie|baby)\\b")

    private const val CLUSTER_GAP_MS = 20_000L
    private const val LEAD_MS = 3_000L
    private const val TAIL_MS = 5_000L
    private const val MIN_HINT_MS = 6_000L

    /** Sound notes of [cues] (text in brackets or parentheses), at the line's start time. */
    fun notes(cues: List<SubtitleProfanity.Cue>): List<Note> = cues.flatMap { cue ->
        NOTE.findAll(cue.text).map { Note(cue.startMs, normalise(it.groupValues[1])) }.filter { it.text.isNotBlank() }.toList()
    }

    /** "BreathingHard" and "BREATHING HARD" both become "breathing hard". */
    private fun normalise(raw: String): String =
        raw.replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace(Regex("<[^>]*>"), " ")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}' ]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Groups of telling notes, as possible kissing or sex scenes. */
    fun hints(cues: List<SubtitleProfanity.Cue>): List<Hint> {
        val telling = notes(cues)
            .filter { !ELSEWHERE.containsMatchIn(it.text) }
            .mapNotNull { n ->
                when {
                    SEX.containsMatchIn(n.text) -> n to "sex"
                    KISS.containsMatchIn(n.text) && !KISS_HARMLESS.containsMatchIn(n.text) -> n to "kissing"
                    SUPPORT.containsMatchIn(n.text) -> n to "support"
                    else -> null
                }
            }
            .sortedBy { it.first.timeMs }
        val groups = mutableListOf<MutableList<Pair<Note, String>>>()
        for (item in telling) {
            val last = groups.lastOrNull()
            if (last != null && item.first.timeMs - last.last().first.timeMs <= CLUSTER_GAP_MS) last += item else groups += mutableListOf(item)
        }
        return groups.mapNotNull { group ->
            val sex = group.count { it.second == "sex" }
            val kiss = group.count { it.second == "kissing" }
            val kind = when {
                sex >= 2 || (sex >= 1 && group.size >= 2) -> "sex"
                kiss >= 1 -> "kissing"
                else -> return@mapNotNull null // only breathing, sighs...: not telling on their own
            }
            val start = (group.first().first.timeMs - LEAD_MS).coerceAtLeast(0L)
            val end = maxOf(group.last().first.timeMs + TAIL_MS, start + MIN_HINT_MS)
            Hint(start, end, kind, group.map { it.first.text }.distinct().take(8))
        }
    }
}
