package com.nuvio.tv.core.cleanstream

import android.content.Context
import com.nuvio.tv.domain.model.MetaPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * NuvioTv-Clean: films and shows with strong sexual content or nudity (such as 365
 * Days) are left out of the Nuvio Clean rows on children's profiles ("skip by itself"),
 * the owner's request: skipping scenes doesn't make such a film suitable for children.
 * The skip server lists them (GET /api/not-for-children); the list is kept on the TV
 * so the rows stay filtered offline too.
 */
object CleanStreamChildrenFilter {
    private const val PREFS = "clean_stream_children_filter"
    private const val KEY_IDS = "ids"

    @Volatile private var ids: Set<String> = emptySet()

    /** The list saved on this TV. */
    fun init(context: Context) {
        val saved = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_IDS, null) ?: return
        ids = saved.split(',').filter { it.startsWith("tt") }.toSet()
    }

    /** Fetch the current list from the skip server (kept on the TV for next time). */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        val server = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')
        val loaded = runCatching {
            val connection = URL("$server/api/not-for-children").openConnection() as HttpURLConnection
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

    /**
     * An editor's choice for everyone: [hide] true = not for children, false = fine for
     * children. True when the server accepted it (the list is then loaded again).
     */
    suspend fun setChoice(context: Context, imdbId: String, hide: Boolean): Boolean = withContext(Dispatchers.IO) {
        val id = imdbId.substringBefore(':')
        val server = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')
        val ok = runCatching {
            val connection = URL("$server/api/editor/children/$id").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "PUT"
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.doOutput = true
                connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
                connection.setRequestProperty("Content-Type", "application/json")
                CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() }
                    ?.let { connection.setRequestProperty("X-CleanStream-Editor", it) }
                val body = JSONObject().put("choice", if (hide) "hide" else "show").toString()
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                connection.responseCode in 200..299
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
        if (ok) {
            ids = if (hide) ids + id else ids - id
            runCatching { refresh(context) }
            CleanStreamRowsRefresh.request()
        }
        ok
    }

    /** True when the server lists [imdbId] as not for children. */
    fun isNotForChildren(imdbId: String): Boolean = imdbId.substringBefore(':') in ids

    /** True on a children's profile ("skip by itself") with Nuvio Clean on. */
    private fun childrensProfile(): Boolean {
        val config = CleanStreamSettings.current
        return config.enabled && !config.skipWithButton
    }

    /**
     * [items] of a row from the Nuvio Clean add-on ([addonId]) as a children's profile
     * sees them: without the titles that aren't for children. Other add-ons' rows and
     * other profiles are left as they are.
     */
    fun forRow(addonId: String, items: List<MetaPreview>): List<MetaPreview> {
        if (addonId != CleanStreamFirstRun.ADDON_ID || ids.isEmpty() || !childrensProfile()) return items
        return items.filterNot { item ->
            (item.imdbId ?: item.id).substringBefore(':') in ids || item.id.substringBefore(':') in ids
        }
    }
}
