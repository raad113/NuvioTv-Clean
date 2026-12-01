package com.nuvio.tv.core.cleanstream

import android.content.Context
import coil3.request.ImageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** NuvioTv-Clean: the poster and backdrop an editor chose for a title (null = the original). */
data class ChosenArtwork(val poster: String?, val background: String?)

/** One picture an editor can choose: a small [preview] and the [url] used once chosen. */
data class ArtworkOption(val preview: String, val url: String)

/** Which picture the editor is choosing. */
enum class ArtworkKind { POSTER, BACKGROUND }

/** The picker that is open: [kind] for [contentId] ([title] for its heading). */
data class ArtworkPickerRequest(val contentId: String, val title: String, val kind: ArtworkKind)

/**
 * NuvioTv-Clean: posters and backdrops chosen by trusted editors (the owner's idea),
 * shown to everyone instead of the originals, e.g. when an original poster shows too
 * much. The choices come from the skip server (GET /api/artwork) and are kept on the
 * TV. While a card or details page is composed, the addresses of its original
 * pictures are noted ([register]); the image loader's [Interceptor] then loads the
 * chosen picture instead, wherever the original would appear (poster, home backdrop,
 * details page).
 */
object CleanStreamArtwork {
    private const val PREFS = "clean_stream_artwork"
    private const val KEY_ITEMS = "items"

    private val _chosen = MutableStateFlow<Map<String, ChosenArtwork>>(emptyMap())
    val chosen: StateFlow<Map<String, ChosenArtwork>> = _chosen.asStateFlow()

    /** Original picture (by [keyOf]) -> the chosen picture's address. */
    private val replacements = ConcurrentHashMap<String, String>()

    private val _picker = MutableStateFlow<ArtworkPickerRequest?>(null)
    /** The editor's picker, when open. */
    val picker: StateFlow<ArtworkPickerRequest?> = _picker.asStateFlow()

    fun openPicker(request: ArtworkPickerRequest) { _picker.value = request }
    fun closePicker() { _picker.value = null }

    /** The choices saved on this TV, so they show from the first frame, also offline. */
    fun init(context: Context) {
        val saved = prefs(context).getString(KEY_ITEMS, null) ?: return
        runCatching { _chosen.value = parse(JSONObject(saved)) }
    }

    /** Fetch the current choices from the skip server (kept on the TV for next time). */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        val body = get("${server(context)}/api/artwork") ?: return@withContext
        val items = runCatching { JSONObject(body).optJSONObject("items") }.getOrNull() ?: return@withContext
        _chosen.value = parse(items)
        prefs(context).edit().putString(KEY_ITEMS, items.toString()).apply()
    }

    /**
     * Note the original pictures of [contentId]: where an editor chose another poster or
     * backdrop, the image loader shows that one instead. Called while a card or page is
     * composed, before its images load.
     */
    fun register(contentId: String?, poster: String?, background: String?) {
        val choice = choiceFor(contentId) ?: return
        choice.poster?.let { chosen -> keyOf(poster)?.let { replacements[it] = chosen } }
        choice.background?.let { chosen -> keyOf(background)?.let { replacements[it] = chosen } }
    }

    fun choiceFor(contentId: String?): ChosenArtwork? {
        if (contentId.isNullOrBlank() || !CleanStreamSettings.current.enabled) return null
        return _chosen.value[contentId.substringBefore(':')]
    }

    /** The chosen picture to load instead of [data], or null to load it as it is. */
    fun replacementFor(data: Any?): String? {
        if (replacements.isEmpty() || !CleanStreamSettings.current.enabled) return null
        val key = keyOf(data?.toString()) ?: return null
        return replacements[key]?.takeIf { it != data.toString() }
    }

    /**
     * The same picture is asked for in different sizes (TMDB w342, w780, original),
     * so pictures are matched by their file name, or by the IMDb id in addresses that
     * carry one (such as metahub's).
     */
    internal fun keyOf(url: String?): String? {
        if (url.isNullOrBlank() || !url.startsWith("http")) return null
        Regex("/(tt\\d+)(/|\\.|$)").find(url)?.let { match ->
            val kind = if (url.contains("background", ignoreCase = true) || url.contains("backdrop", ignoreCase = true)) "bg" else "img"
            return match.groupValues[1] + "|" + kind + "|" + url.substringAfter("://").substringBefore('/')
        }
        val file = url.substringBefore('?').substringAfterLast('/')
        return file.takeIf { it.length >= 8 }
    }

    /* ---------------- Editors ---------------- */

    /** The pictures TMDB has for [contentId], or null when they can't be loaded. */
    suspend fun options(context: Context, contentId: String): Pair<List<ArtworkOption>, List<ArtworkOption>>? =
        withContext(Dispatchers.IO) {
            val id = contentId.substringBefore(':')
            val body = get("${server(context)}/api/editor/artwork/$id/options") ?: return@withContext null
            runCatching {
                val json = JSONObject(body)
                fun list(array: JSONArray?) = (0 until (array?.length() ?: 0)).mapNotNull { i ->
                    val o = array!!.optJSONObject(i) ?: return@mapNotNull null
                    val url = o.optString("url").takeIf { it.startsWith("https://image.tmdb.org/") } ?: return@mapNotNull null
                    ArtworkOption(preview = o.optString("preview").ifBlank { url }, url = url)
                }
                list(json.optJSONArray("posters")) to list(json.optJSONArray("backdrops"))
            }.getOrNull()
        }

    /**
     * Save an editor's choice for everyone: [url] for [kind], or the original when null.
     * True when the server took it; the choice shows on this TV straight away.
     */
    suspend fun choose(context: Context, contentId: String, kind: ArtworkKind, url: String?): Boolean =
        withContext(Dispatchers.IO) {
            val id = contentId.substringBefore(':')
            val field = if (kind == ArtworkKind.POSTER) "poster" else "background"
            val body = JSONObject().put(field, url ?: JSONObject.NULL).toString()
            val ok = send("PUT", "${server(context)}/api/editor/artwork/$id", body)
            if (ok) {
                val current = _chosen.value[id] ?: ChosenArtwork(null, null)
                val updated = if (kind == ArtworkKind.POSTER) current.copy(poster = url) else current.copy(background = url)
                _chosen.value = if (updated.poster == null && updated.background == null) _chosen.value - id
                else _chosen.value + (id to updated)
                // Originals already on screen are swapped on their next load; drop old swaps of this title
                if (url == null) replacements.values.removeAll { it == (if (kind == ArtworkKind.POSTER) current.poster else current.background) }
                runCatching { refresh(context) }
            }
            ok
        }

    /* ---------------- Loading ---------------- */

    /** Loads the chosen picture instead of the original (added in NuvioApplication). */
    class Interceptor : coil3.intercept.Interceptor {
        override suspend fun intercept(chain: coil3.intercept.Interceptor.Chain): ImageResult {
            val replacement = replacementFor(chain.request.data) ?: return chain.proceed()
            val request = chain.request.newBuilder().data(replacement).build()
            return chain.withRequest(request).proceed()
        }
    }

    private fun parse(items: JSONObject): Map<String, ChosenArtwork> =
        items.keys().asSequence().mapNotNull { id ->
            val o = items.optJSONObject(id) ?: return@mapNotNull null
            fun field(name: String) = o.optString(name).takeIf { it.startsWith("https://image.tmdb.org/") }
            val art = ChosenArtwork(poster = field("poster"), background = field("background"))
            if (art.poster == null && art.background == null) null else id to art
        }.toMap()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun server(context: Context) = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')

    private fun connect(url: String, method: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "NuvioTv-Clean")
            setRequestProperty("Accept", "application/json")
            CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("X-CleanStream-Editor", it) }
        }

    private fun get(url: String): String? = runCatching {
        val connection = connect(url, "GET")
        try {
            if (connection.responseCode !in 200..299) null
            else connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun send(method: String, url: String, json: String): Boolean = runCatching {
        val connection = connect(url, method)
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }.getOrDefault(false)
}
