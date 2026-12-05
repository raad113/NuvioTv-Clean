package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: "Best for this TV" (the owner's request, December 2026). Among the
 * streams offered for a film or episode, pick the one that
 *  1. is the copy the scenes were marked on (same file size, or the same release name),
 *     so the skips land exactly where they should,
 *  2. this TV can show (resolution, HDR, Dolby Vision, HEVC/AV1 decoding), and
 *  3. this internet connection can play without stopping (size / running time).
 * The stream list shows it first with a tag and the reasons; the viewer still chooses.
 * No Android code: tested by CleanStreamBestCopyTest.
 */
object CleanStreamBestCopy {

    /** What this TV can show (see CleanStreamDeviceCaps). */
    data class Caps(
        val maxHeight: Int = 1080,
        val hevc4k: Boolean = false,
        val av1: Boolean = false,
        val hdr10: Boolean = false,
        val dolbyVision: Boolean = false,
    )

    /** One stream as offered: its texts and, when known, its file size in bytes. */
    data class Candidate(val text: String, val sizeBytes: Long?, val torrentOnly: Boolean = false, val stalledHere: Boolean = false)

    /** A copy the scenes were marked on (from the skip server). */
    data class MarkedCopy(val name: String, val sizeBytes: Long?, val byEditor: Boolean)

    enum class Reason { MARKED_EXACT, MARKED_RELEASE, UHD, FULL_HD, HDR, DOLBY_VISION, FITS_INTERNET }

    data class Pick(val index: Int, val reasons: List<Reason>)

    /** What a stream's name says about the picture. */
    data class Release(
        val height: Int,
        val hdr: Boolean,
        val dolbyVision: Boolean,
        val hevc: Boolean,
        val av1: Boolean,
        val sizeBytes: Long?,
    )

    private val SIZE = Regex("""(\d+(?:[.,]\d+)?)\s*(gb|gib|mb|mib)\b""")

    fun describe(c: Candidate): Release {
        val t = c.text.lowercase().replace("dolby vision", "dolbyvision").replace("web-dl", "webdl")
        val words = t.split(Regex("[^a-z0-9+]+")).toSet()
        val height = when {
            "2160p" in words || "4k" in words || "uhd" in words -> 2160
            "1440p" in words -> 1440
            "1080p" in words || "1080i" in words || "fhd" in words -> 1080
            "720p" in words || "hd" in words -> 720
            "576p" in words || "480p" in words || "sd" in words -> 480
            else -> 0
        }
        val dv = "dv" in words || "dovi" in words || "dolbyvision" in words
        val hdr = words.any { it == "hdr" || it == "hdr10" || it == "hdr10+" || it == "hdr10plus" }
        val hevc = words.any { it == "x265" || it == "h265" || it == "hevc" }
        val av1 = "av1" in words
        val size = c.sizeBytes?.takeIf { it > 0 } ?: SIZE.find(t)?.let { m ->
            val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
            val unit = if (m.groupValues[2].startsWith("g")) 1_000_000_000.0 else 1_000_000.0
            (n * unit).toLong()
        }
        return Release(height, hdr, dv, hevc, av1, size)
    }

    /** Release words shared by two names (resolution, source, group...). */
    internal fun releaseWords(text: String): Set<String> =
        text.lowercase()
            .replace(Regex("""\.(mkv|mp4|avi|ts|m2ts)$"""), "")
            .replace("web-dl", "webdl").replace("blu-ray", "bluray")
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in COMMON }
            .toSet()

    private val COMMON = setOf("the", "a", "an", "of", "and", "mkv", "mp4", "avi")

    /**
     * Mbps needed to play a file of [sizeBytes] lasting [runtimeMinutes], or null when
     * either is unknown.
     */
    fun neededMbps(sizeBytes: Long?, runtimeMinutes: Int?): Double? {
        if (sizeBytes == null || sizeBytes <= 0 || runtimeMinutes == null || runtimeMinutes <= 0) return null
        return sizeBytes * 8.0 / (runtimeMinutes * 60.0) / 1_000_000.0
    }

    /**
     * The best of [candidates] for this TV, or null when there is nothing to choose
     * (fewer than two streams, or none this TV can play well).
     * [speedMbps]: this connection's measured speed, null if unknown.
     */
    fun pick(
        candidates: List<Candidate>,
        marked: List<MarkedCopy>,
        caps: Caps,
        speedMbps: Double?,
        runtimeMinutes: Int?,
    ): Pick? {
        if (candidates.size < 2 && marked.isEmpty()) return null
        var best: Pick? = null
        var bestScore = Double.NEGATIVE_INFINITY
        candidates.forEachIndexed { index, c ->
            val r = describe(c)
            val reasons = mutableListOf<Reason>()
            var score = 0.0

            // 1. The copy the scenes were marked on
            val exact = r.sizeBytes != null && marked.any { m ->
                m.sizeBytes != null && kotlin.math.abs(m.sizeBytes - r.sizeBytes) <= m.sizeBytes / 500
            }
            val words = releaseWords(c.text)
            val sameRelease = !exact && marked.any { m ->
                val mw = releaseWords(m.name)
                mw.size >= 3 && mw.count { it in words } >= (mw.size * 0.7)
            }
            when {
                exact -> { score += 100; reasons += Reason.MARKED_EXACT }
                sameRelease -> { score += 60; reasons += Reason.MARKED_RELEASE }
            }
            if ((exact || sameRelease) && marked.any { it.byEditor }) score += 5

            // 2. What this TV can show
            if (r.height > 0) {
                val shown = minOf(r.height, caps.maxHeight)
                score += shown / 2160.0 * 40
                if (r.height > caps.maxHeight) score -= 25 // sent in 4K, shown in HD: wasted
                if (r.height >= 2160 && r.hevc && !caps.hevc4k) score -= 60
            }
            if (r.av1 && !caps.av1) score -= 60
            if (r.dolbyVision) {
                when {
                    caps.dolbyVision -> score += 10
                    r.hdr && caps.hdr10 -> Unit // plays as HDR10
                    else -> score -= 40 // colours come out wrong
                }
            } else if (r.hdr) {
                if (caps.hdr10) score += 8 else score -= 10
            }
            if (c.torrentOnly) score -= 15
            if (c.stalledHere) score -= 1000 // froze at the same spot on this TV

            // 3. This internet connection
            val needed = neededMbps(r.sizeBytes, runtimeMinutes)
            var fits = false
            if (needed != null) {
                val available = speedMbps ?: 25.0
                if (needed * 1.4 > available) score -= 200 else fits = speedMbps != null
            }

            if (r.height >= 2160 && caps.maxHeight >= 2160 && (!r.hevc || caps.hevc4k)) reasons += Reason.UHD
            else if (r.height == 1080) reasons += Reason.FULL_HD
            if (r.dolbyVision && caps.dolbyVision) reasons += Reason.DOLBY_VISION
            else if (r.hdr && caps.hdr10) reasons += Reason.HDR
            if (fits) reasons += Reason.FITS_INTERNET

            if (score > bestScore) {
                bestScore = score
                best = Pick(index, reasons)
            }
        }
        // Not worth a tag when even the best one can't play well here (too slow, wrong colours...)
        return best?.takeIf { bestScore > 0 }
    }
}
