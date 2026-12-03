package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.Subtitle

/*
 * NuvioTv-Clean: when several subtitles in the preferred language are offered,
 * pick the one made for the same release as the video.
 *
 * Subtitle add-ons name each file after the release it was timed for, e.g.
 * "The.Terminator.1984.4K.HDR.DV.2160p.BDRemux". A subtitle for the same
 * release (same resolution, source, group) is timed like the video, so the
 * timing is right before AutoSync even starts; one for another release can be
 * several seconds out. The words of the video's file name and stream
 * description are compared with each subtitle's name; the most shared wins,
 * and on a tie the add-ons' own order is kept.
 */

/** Release words that mean the same thing ("4k" and "2160p"). */
private val SAME = mapOf(
    "4k" to "2160p", "uhd" to "2160p",
    "bdremux" to "remux", "bluray" to "bluray", "bdrip" to "bluray", "brrip" to "bluray", "bd" to "bluray",
    "webdl" to "web", "webrip" to "web",
    "dovi" to "dv", "dolbyvision" to "dv",
    "h265" to "x265", "hevc" to "x265", "h264" to "x264", "avc" to "x264",
)

/** Words that every release of a film shares, or that say nothing about the timing. */
private val IGNORE = setOf("the", "a", "an", "of", "and", "srt", "sub", "subs", "mkv", "mp4", "avi", "ar", "ara", "arabic", "eng", "english")

private fun releaseWords(text: String?): Set<String> {
    if (text.isNullOrBlank()) return emptySet()
    val words = text.lowercase()
        .replace(Regex("\\[[^\\]]*%\\]"), " ") // "[57%]" match scores
        .replace("web-dl", "webdl").replace("blu-ray", "bluray").replace("dolby vision", "dolbyvision")
        .split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 2 && it !in IGNORE }
    return words.flatMap { w -> listOfNotNull(w, SAME[w]) }.toSet()
}

/**
 * The subtitle among [candidates] (all in the wanted language) whose name is
 * closest to the video's release, or the first one when nothing tells them apart.
 */
internal fun PlayerRuntimeController.releaseMatchedSubtitle(candidates: List<Subtitle>): Subtitle? {
    if (candidates.size <= 1) return candidates.firstOrNull()
    // The subtitle that synced well for this film and file last time comes first
    rememberedGoodSubtitle(candidates)?.let { return it }
    return rankedByRelease(candidates).first()
}

/**
 * [candidates] best match first (the owner's request): the subtitle made for the same
 * release as the video, then the next closest, and so on; on a tie the add-ons' order
 * is kept. The subtitle menu shows them in this order, and AutoSync tries the next one
 * when a subtitle can't be matched.
 */
internal fun PlayerRuntimeController.rankedByRelease(candidates: List<Subtitle>): List<Subtitle> {
    if (candidates.size <= 1) return candidates
    val video = releaseWords(currentFilename) + releaseWords(currentStreamDescription) +
        releaseWords(streamFilenameFromUrl(currentStreamUrl))
    if (video.isEmpty()) return candidates
    return candidates.sortedByDescending { subtitle ->
        (releaseWords(subtitle.id) + releaseWords(runCatching { java.net.URLDecoder.decode(subtitle.url.substringAfterLast('/'), "UTF-8") }.getOrNull()))
            .count { it in video }
    }
}
