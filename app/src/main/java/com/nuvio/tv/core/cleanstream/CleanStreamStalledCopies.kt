package com.nuvio.tv.core.cleanstream

import android.content.Context

/**
 * NuvioTv-Clean: copies (files) that stopped loading at the same spot on this TV
 * (December 2026: an episode froze at 15:19 every time, a different source played).
 * The player records them; "Best for this TV" never recommends them again and the
 * stream list shows them last. Only the file name and size are kept, never a link.
 */
object CleanStreamStalledCopies {
    private const val PREFS = "cleanstream_stalled_copies"
    private const val KEY = "list"
    private const val MAX = 200

    private fun entry(videoId: String, name: String?, size: Long?): String =
        "$videoId|${size ?: ""}|${name.orEmpty().lowercase()}"

    fun remember(context: Context, videoId: String, name: String?, size: Long?) {
        if (name.isNullOrBlank() && size == null) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val list = prefs.getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }.toMutableList()
        val e = entry(videoId, name, size)
        list.remove(e)
        list.add(e)
        prefs.edit().putString(KEY, list.takeLast(MAX).joinToString("\n")).apply()
    }

    /** Name/size pairs that stalled for [videoId]. */
    fun forVideo(context: Context, videoId: String): List<Pair<String, Long?>> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty().split('\n')
            .filter { it.startsWith("$videoId|") }
            .map { line ->
                val rest = line.removePrefix("$videoId|")
                rest.substringAfter('|') to rest.substringBefore('|').toLongOrNull()
            }

    /** True when a stream with [text] (its names) and [size] is one of [stalled]. */
    fun matches(stalled: List<Pair<String, Long?>>, text: String, size: Long?): Boolean {
        val t = text.lowercase()
        return stalled.any { (name, s) ->
            (s != null && size != null && s == size) || (name.length >= 8 && t.contains(name))
        }
    }
}
