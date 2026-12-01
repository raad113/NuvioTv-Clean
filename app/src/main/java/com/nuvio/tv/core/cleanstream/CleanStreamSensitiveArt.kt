package com.nuvio.tv.core.cleanstream

import android.content.Context
import coil3.request.ErrorResult
import coil3.request.ImageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * NuvioTv-Clean: covers the posters and backdrops of films whose artwork is often
 * sexual (365 Days), the owner's request. A picture can't be judged on the TV, so the
 * skip data decides: the server lists the films with strong sexual content or nudity
 * (GET /api/sensitive-artwork). When a card or details page shows one of them, its
 * picture addresses are noted here, and [Interceptor] stops the image loader from
 * drawing them anywhere (poster, home backdrop, details page). The card then shows
 * the film's name instead.
 */
object CleanStreamSensitiveArt {
    private const val PREFS = "clean_stream_sensitive_art"
    private const val KEY_IDS = "ids"

    @Volatile private var ids: Set<String> = emptySet()
    private val blocked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The list saved on this TV, so artwork is covered from the first frame, also offline. */
    fun init(context: Context) {
        val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_IDS, null) ?: return
        ids = saved.split(',').filter { it.startsWith("tt") }.toSet()
    }

    /** Fetch the current list from the skip server (kept on the TV for next time). */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        val server = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')
        val loaded = runCatching {
            val connection = java.net.URL("$server/api/sensitive-artwork").openConnection() as java.net.HttpURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
                if (connection.responseCode != 200) return@runCatching null
                val array = JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).optJSONArray("ids")
                    ?: return@runCatching null
                (0 until array.length()).map { array.optString(it) }.filter { it.matches(Regex("tt\\d+")) }.toSet()
            } finally {
                connection.disconnect()
            }
        }.getOrNull() ?: return@withContext
        ids = loaded
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_IDS, loaded.joinToString(",")).apply()
    }

    /** True when [id]'s artwork is covered (Nuvio Clean on, and the film is on the list). */
    fun isSensitive(id: String?): Boolean {
        if (id.isNullOrBlank() || !CleanStreamSettings.current.enabled) return false
        return id.substringBefore(':') in ids
    }

    /**
     * Note the picture addresses of [id] (poster, backdrop...) when its artwork is
     * covered. Called while a card or page is composed, before its images load.
     */
    fun register(id: String?, vararg urls: String?) {
        if (!isSensitive(id)) return
        urls.forEach { url -> keyOf(url)?.let(blocked::add) }
    }

    /** True when the image loader must not draw this picture. */
    fun isBlocked(data: Any?): Boolean {
        if (blocked.isEmpty() || !CleanStreamSettings.current.enabled) return false
        val key = keyOf(data?.toString()) ?: return false
        return key in blocked
    }

    /**
     * The same picture can be asked for in different sizes (TMDB w342, w780, original),
     * so pictures are matched by their file name, or by the IMDb id in addresses that
     * carry one (such as metahub's).
     */
    internal fun keyOf(url: String?): String? {
        if (url.isNullOrBlank() || !url.startsWith("http")) return null
        Regex("/(tt\\d+)(/|\\.|$)").find(url)?.let { return it.groupValues[1] + "|" + url.substringAfter("://").substringBefore('/') }
        val file = url.substringBefore('?').substringAfterLast('/')
        return file.takeIf { it.length >= 8 }
    }

    /** Stops covered pictures in the image loader (added in NuvioApplication). */
    class Interceptor : coil3.intercept.Interceptor {
        override suspend fun intercept(chain: coil3.intercept.Interceptor.Chain): ImageResult {
            if (isBlocked(chain.request.data)) {
                return ErrorResult(image = null, request = chain.request, throwable = IllegalStateException("Covered by Nuvio Clean"))
            }
            return chain.proceed()
        }
    }
}
