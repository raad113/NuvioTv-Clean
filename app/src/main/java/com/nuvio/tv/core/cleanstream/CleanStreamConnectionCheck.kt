package com.nuvio.tv.core.cleanstream

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** NuvioTv-Clean: what the connection check found wrong (see [CleanStreamConnectionCheck]). */
enum class ConnectionProblem { NO_INTERNET, NO_PICTURES, NO_SKIP_SERVER }

/**
 * NuvioTv-Clean: a light connection check, once a minute (the owner's request, after a
 * VPN quietly stopped every poster loading). Three tiny requests: the internet, the
 * picture service the posters come from (a VPN can block it while the rest works),
 * and the skip server. A problem is only reported after two checks in a row, so a
 * short hiccup shows nothing; the note goes away by itself once it works again.
 */
object CleanStreamConnectionCheck {
    private const val INTERNET = "https://connectivitycheck.gstatic.com/generate_204"
    private const val PICTURES = "https://image.tmdb.org/t/p/w92/"
    private const val TIMEOUT_MS = 8_000

    private val _problem = MutableStateFlow<ConnectionProblem?>(null)
    /** The problem to show, or null when everything works. */
    val problem: StateFlow<ConnectionProblem?> = _problem.asStateFlow()

    private var lastSeen: ConnectionProblem? = null

    /** Run one check (call about once a minute). */
    suspend fun checkOnce(context: Context) {
        val server = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')
        val found = coroutineScope {
            val internet = async { reachable(INTERNET) }
            val pictures = async { reachable(PICTURES) }
            val skips = async { reachable("$server/api/health") }
            when {
                !internet.await() && !pictures.await() -> ConnectionProblem.NO_INTERNET
                !pictures.await() -> ConnectionProblem.NO_PICTURES
                CleanStreamSettings.current.enabled && !skips.await() -> ConnectionProblem.NO_SKIP_SERVER
                else -> null
            }
        }
        // Only a problem seen twice in a row is shown; one that's gone clears at once
        _problem.value = if (found != null && found == lastSeen) found else if (found == null) null else _problem.value
        lastSeen = found
    }

    /** True when [url] gave any answer at all (a 404 still means the host is reachable). */
    private suspend fun reachable(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
                connection.responseCode > 0
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
    }
}
