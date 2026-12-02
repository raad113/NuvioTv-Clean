package com.nuvio.tv.core.cleanstream

import android.content.Context
import com.nuvio.tv.data.remote.supabase.AvatarCatalogItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * NuvioTv-Clean: Nuvio Clean's own profile pictures (the owner's request, December 2026):
 * cute animals, cinema things, hobbies and friendly characters, served by the skip
 * server (GET /api/avatars, pictures under /avatars/). They are added to Nuvio's
 * avatar catalog, first in the picker. The list is kept on the TV for offline use.
 */
object CleanStreamAvatars {
    const val ID_PREFIX = "nuvioclean-"
    private const val PREFS = "clean_stream_avatars"
    private const val KEY_JSON = "avatars_json"

    /** Picker tabs, in this order, ahead of Nuvio's own. */
    val CATEGORY_NAMES = linkedMapOf(
        "animals" to "Cute animals",
        "characters" to "Characters",
        "cinema" to "Cinema",
        "fun" to "Fun",
    )

    @Volatile private var cached: List<AvatarCatalogItem>? = null

    /** The pictures (from memory, the server, or the copy kept on this TV). */
    suspend fun catalog(context: Context): List<AvatarCatalogItem> = withContext(Dispatchers.IO) {
        cached?.let { return@withContext it }
        val server = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val fresh = runCatching {
            val connection = URL("$server/api/avatars").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 6_000
                connection.readTimeout = 8_000
                connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
                if (connection.responseCode != 200) null
                else connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
        if (fresh != null) prefs.edit().putString(KEY_JSON, fresh).apply()
        val json = fresh ?: prefs.getString(KEY_JSON, null) ?: return@withContext emptyList()
        val list = parse(json, server)
        if (fresh != null && list.isNotEmpty()) cached = list
        list
    }

    private fun parse(json: String, server: String): List<AvatarCatalogItem> = runCatching {
        val array = JSONObject(json).optJSONArray("avatars") ?: return@runCatching emptyList()
        val order = CATEGORY_NAMES.keys.toList()
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").takeIf { it.matches(Regex("[a-z0-9-]{1,40}")) } ?: return@mapNotNull null
            val image = o.optString("image").takeIf { it.startsWith("/avatars/") } ?: return@mapNotNull null
            val category = o.optString("category")
            AvatarCatalogItem(
                id = ID_PREFIX + id,
                displayName = o.optString("name").ifBlank { id },
                imageUrl = server + image,
                category = CATEGORY_NAMES[category] ?: "Nuvio Clean",
                sortOrder = order.indexOf(category).coerceAtLeast(0) * 1000 + i,
                bgColor = o.optString("bgColor").takeIf { it.matches(Regex("#[0-9A-Fa-f]{6}")) },
            )
        }
    }.getOrDefault(emptyList())
}
