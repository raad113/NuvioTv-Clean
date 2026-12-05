package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: the US age rating (TMDB) with the age it stands for, shown on the
 * stream screen (the owner's request, December 2026), e.g. "PG-13 · 13+".
 */
object CleanStreamAgeRating {
    /** The age a US film or TV rating stands for: 0 = all ages, null = unknown. */
    fun minimumAge(rating: String): Int? = when (rating.trim().uppercase()) {
        "G", "TV-Y", "TV-G" -> 0
        "TV-Y7", "TV-Y7-FV" -> 7
        "PG", "TV-PG" -> 8
        "PG-13" -> 13
        "TV-14" -> 14
        "R" -> 17
        "NC-17", "TV-MA" -> 18
        else -> null
    }

    /** "PG-13 · 13+", "G · All ages", or the rating alone when its age is unknown. */
    fun label(rating: String, allAges: String = "All ages"): String {
        val r = rating.trim()
        return when (val age = minimumAge(r)) {
            null -> r
            0 -> "$r · $allAges"
            else -> "$r · $age+"
        }
    }
}
