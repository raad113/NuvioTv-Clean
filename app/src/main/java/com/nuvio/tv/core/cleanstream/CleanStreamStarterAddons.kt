package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * NuvioTv-Clean: starter add-ons. The owner picks a few add-ons on the skip
 * server's admin page; the first time a set of add-ons is used on this TV (the
 * main one, or a profile with its own), the app asks once whether to add them,
 * so viewers who have never added an add-on still have something to watch.
 *
 * The answer is kept on the TV and survives app updates: the question is never
 * asked again for that set, whatever the answer. The server only hands out plain
 * add-on addresses (no settings or keys in them), so nobody's keys are shared.
 */
data class StarterAddon(val name: String, val url: String)

/** The question waiting to be shown: [addons] for the add-on set [storeKey]. */
data class StarterAddonsOffer(val storeKey: Int, val addons: List<StarterAddon>)

object CleanStreamStarterAddons {
    private const val TAG = "CleanStreamStarter"
    private const val PREFS = "clean_stream_starter_addons"
    private const val KEY_ASKED_PREFIX = "asked_v1_"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _offer = MutableStateFlow<StarterAddonsOffer?>(null)

    /** The question to show on Home, or null. */
    val offer: StateFlow<StarterAddonsOffer?> = _offer.asStateFlow()

    /** Adds one add-on (set by CleanStreamFirstRun, which has the add-on store). */
    @Volatile internal var addAddon: (suspend (String) -> Unit)? = null

    @Volatile private var appContext: Context? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** True once this add-on set was asked about (yes or no). */
    fun wasAsked(context: Context, storeKey: Int): Boolean =
        prefs(context).getBoolean(KEY_ASKED_PREFIX + storeKey, false)

    private fun markAsked(context: Context, storeKey: Int) {
        prefs(context).edit().putBoolean(KEY_ASKED_PREFIX + storeKey, true).apply()
    }

    /**
     * Prepare the question for [storeKey] unless it was asked before. [installedUrls]
     * are the add-ons this set already has; those are not offered again.
     */
    suspend fun check(context: Context, storeKey: Int, installedUrls: Collection<String>) {
        appContext = context.applicationContext
        if (wasAsked(context, storeKey)) return
        val server = CleanStreamSettings.config(context).value.serverUrl
        // Null: the server couldn't be reached; ask on a later start instead
        val list = CleanStreamClient.fetchStarterAddons(server) ?: return
        // The owner hasn't picked any yet: nothing to ask, and keep asking later
        if (list.isEmpty()) return
        val have = installedUrls.map(::sameAddress).toSet()
        val missing = list.filter { sameAddress(it.url) !in have }
        if (missing.isEmpty()) {
            markAsked(context, storeKey)
            return
        }
        _offer.value = StarterAddonsOffer(storeKey, missing)
    }

    /** The viewer answered: add the add-ons ([accept]) or not. Never asked again either way. */
    fun answer(accept: Boolean) {
        val offer = _offer.value ?: return
        _offer.value = null
        val context = appContext ?: return
        markAsked(context, offer.storeKey)
        if (!accept) return
        val add = addAddon ?: return
        scope.launch {
            offer.addons.forEach { addon ->
                runCatching { add(addon.url) }
                    .onFailure { Log.w(TAG, "Could not add ${addon.name}: ${it.message}") }
            }
        }
    }

    /** Hide the question without answering (the profile changed): asked again next time. */
    fun clear() {
        _offer.value = null
    }

    /** Addresses compared without /manifest.json, a trailing slash or letter case. */
    internal fun sameAddress(url: String): String =
        url.trim().removeSuffix("/").removeSuffix("/manifest.json").removeSuffix("/").lowercase()
}
