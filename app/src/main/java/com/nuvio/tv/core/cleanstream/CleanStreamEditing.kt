package com.nuvio.tv.core.cleanstream

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * NuvioTv-Clean: films an editor is still marking. The server keeps them out of the
 * Nuvio Clean rows until the editor finishes (an editor's first mark starts it). For
 * editors only: the poster menu offers "finished marking" or "still marking".
 */
object CleanStreamEditing {
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    /** Films (IMDb ids, shows by show id) still being marked. */
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    fun isStillMarking(contentId: String): Boolean = contentId.substringBefore(':') in _ids.value

    private val _blocked = MutableStateFlow<Set<String>>(emptySet())
    /** Titles an editor keeps out of every Nuvio Clean row, even when clean. */
    val blocked: StateFlow<Set<String>> = _blocked.asStateFlow()

    /** [hide] true = keep out of every row (for everyone), false = back in the rows. True when saved. */
    suspend fun setBlocked(context: Context, contentId: String, hide: Boolean): Boolean = withContext(Dispatchers.IO) {
        val key = CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() } ?: return@withContext false
        val id = contentId.substringBefore(':')
        val ok = runCatching {
            val connection = open(context, "/api/editor/blocked/$id", "PUT", key)
            try {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(JSONObject().put("blocked", hide).toString().toByteArray(Charsets.UTF_8)) }
                connection.responseCode in 200..299
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
        if (ok) {
            _blocked.value = if (hide) _blocked.value + id else _blocked.value - id
            CleanStreamRowsRefresh.request()
        }
        ok
    }

    /** Load the list (editors only; nothing happens without an editor key). */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        val key = CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() } ?: return@withContext
        val loaded = runCatching {
            val connection = open(context, "/api/editor/editing", "GET", key)
            try {
                if (connection.responseCode != 200) return@runCatching null
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                json.optJSONArray("blocked")?.let { b ->
                    _blocked.value = (0 until b.length()).map { b.optString(it) }.filter { it.startsWith("tt") }.toSet()
                }
                val array = json.optJSONArray("ids") ?: return@runCatching null
                (0 until array.length()).map { array.optString(it) }.filter { it.startsWith("tt") }.toSet()
            } finally {
                connection.disconnect()
            }
        }.getOrNull() ?: return@withContext
        _ids.value = loaded
    }

    /** [stillMarking] true = keep out of the rows, false = finished. True when saved. */
    suspend fun set(context: Context, contentId: String, stillMarking: Boolean): Boolean = withContext(Dispatchers.IO) {
        val key = CleanStreamSettings.current.editorKey.takeIf { it.isNotBlank() } ?: return@withContext false
        val id = contentId.substringBefore(':')
        val ok = runCatching {
            val connection = open(context, "/api/editor/editing/$id", "PUT", key)
            try {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(JSONObject().put("editing", stillMarking).toString().toByteArray(Charsets.UTF_8)) }
                connection.responseCode in 200..299
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
        if (ok) {
            _ids.value = if (stillMarking) _ids.value + id else _ids.value - id
            // The poster's shield (green only once finished) and the rows
            CleanStreamBadges.refresh(id, isShow = contentId.contains(':'))
            CleanStreamRowsRefresh.request()
        }
        ok
    }

    private fun open(context: Context, path: String, method: String, editorKey: String): HttpURLConnection {
        val server = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')
        return (URL("$server$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "NuvioTv-Clean")
            setRequestProperty("X-CleanStream-Editor", editorKey)
        }
    }
}
