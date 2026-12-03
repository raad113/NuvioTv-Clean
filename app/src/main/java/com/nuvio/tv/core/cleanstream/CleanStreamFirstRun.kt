package com.nuvio.tv.core.cleanstream

import android.content.Context
import android.util.Log
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.CollectionsDataStore
import com.nuvio.tv.domain.repository.AddonRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * NuvioTv-Clean built-in setup.
 *
 * On first start (once per device, and once per profile for the collection) it:
 *  - adds the CleanStream add-on, so the CleanStream rows with tagged posters
 *    appear without the viewer installing anything;
 *  - imports the ready-made family collection from the CleanStream server.
 *
 * Each step runs only once: if the viewer later removes the add-on or a
 * collection, it is not added back. Failures (for example no internet on
 * first start) are retried on the next app start until the step succeeds.
 */
@Singleton
class CleanStreamFirstRun @Inject constructor(
    @ApplicationContext private val context: Context,
    private val addonRepository: AddonRepository,
    private val collectionsDataStore: CollectionsDataStore,
    private val profileManager: ProfileManager,
    private val tmdbSettingsDataStore: com.nuvio.tv.data.local.TmdbSettingsDataStore,
) {
    companion object {
        /** The CleanStream add-on's manifest id. */
        const val ADDON_ID = "community.cleanstream"
        private const val TAG = "CleanStreamFirstRun"
        private const val PREFS = "clean_stream_first_run"

        /**
         * Profile ids are reused: a profile created after one was deleted gets its id. Forget
         * what Nuvio Clean remembered for the deleted one (collection imported, add-on added,
         * starter add-ons asked, per-profile settings), or the new profile would get no
         * Nuvio Clean rows and the old profile's settings.
         */
        fun forgetProfile(context: Context, profileId: Int) {
            if (profileId == 1) return
            val suffix = "_$profileId"
            listOf(PREFS, "clean_stream_starter_addons", "clean_stream_settings", "clean_stream_language").forEach { name ->
                val p = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
                val stale = p.all.keys.filter { it.endsWith(suffix) }
                if (stale.isNotEmpty()) p.edit().apply { stale.forEach { remove(it) } }.apply()
            }
        }
        private const val KEY_ADDON_DONE = "addon_added_v1"
        private const val KEY_COLLECTION_DONE_PREFIX = "collection_imported_v1_"
        private const val KEY_FOLDERS_OFFERED_PREFIX = "collection_folders_offered_v1_"

        /**
         * Folders added to the server's collection after profiles had imported it. On the
         * first start with folder syncing, every other folder counts as already offered,
         * so folders a viewer removed on purpose don't come back.
         */
        private val FOLDERS_NEW_SINCE_V1 = setOf("cs-cleanstream-marked-not-confirmed-yet", "cs-cleanstream-not-confirmed-yet")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    fun start() {
        // A language chosen now applies to the open profile's film information at once
        scope.launch {
            CleanStreamLanguage.changes.collect {
                runCatching { applyLanguageToProfile() }
                CleanStreamRowsRefresh.request()
            }
        }
        // The starter add-ons question adds through the add-on store
        CleanStreamStarterAddons.addAddon = { url -> addonRepository.addAddon(url) }
        // Posters and backdrops chosen by editors: the saved ones now, the current ones soon
        CleanStreamArtwork.init(context)
        // Titles left out of the Nuvio Clean rows on children's profiles
        CleanStreamChildrenFilter.init(context)
        scope.launch { runCatching { CleanStreamChildrenFilter.refresh(context) } }
        scope.launch { runCatching { CleanStreamArtwork.refresh(context) } }
        scope.launch {
            runCatching { addAddonOnce() }.onFailure { Log.w(TAG, "Add-on setup failed: ${it.message}") }
            runCatching { keepAddonCurrent() }.onFailure { Log.w(TAG, "Add-on refresh failed: ${it.message}") }
        }
        // Collections belong to a profile: import once for each profile when it becomes active
        scope.launch {
            // Before any profile's settings are read: profiles that exist already keep
            // the scene card; only new ones start as children's profiles
            runCatching {
                CleanStreamSettings.init(context)
                val existing = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                    profileManager.profiles.first { it.isNotEmpty() }
                }
                if (existing != null) CleanStreamSettings.keepExistingSkipModesOnce(existing.map { it.id })
            }.onFailure { Log.w(TAG, "Keeping skip modes failed: ${it.message}") }
            profileManager.activeProfileId.collect { profileId ->
                // Subtitle muting is a per-profile choice
                CleanStreamSettings.setActiveProfile(context, profileId)
                // This profile's own language (English / Arabic), if it has one
                runCatching { CleanStreamLanguage.applyForProfile(context, profileId) }
                // A profile can have its own add-on list (children's profiles often do): it
                // gets the Nuvio Clean add-on once, and its current rows from this server, like
                // the profile the app started with. Before, only that one was kept current, so
                // other profiles kept an old copy (4 rows, old films).
                kotlinx.coroutines.delay(1_500) // let the add-on list switch to this profile
                runCatching { addAddonOnceForProfile(profileId) }
                    .onFailure { Log.w(TAG, "Add-on setup for profile failed: ${it.message}") }
                runCatching { keepAddonCurrent() }
                    .onFailure { Log.w(TAG, "Add-on refresh for profile failed: ${it.message}") }
                runCatching { applyLanguageToProfile() }
                    .onFailure { Log.w(TAG, "Language for profile failed: ${it.message}") }
                runCatching { importCollectionOnce(profileId) }
                    .onFailure { Log.w(TAG, "Collection import failed: ${it.message}") }
                runCatching { addNewCollectionFolders(profileId) }
                    .onFailure { Log.w(TAG, "Collection folder update failed: ${it.message}") }
                runCatching { offerStarterAddons(profileId) }
                    .onFailure { Log.w(TAG, "Starter add-ons check failed: ${it.message}") }
            }
        }
    }

    /**
     * The app language chosen for Nuvio Clean also sets the language of films' and shows'
     * information (TMDB) for each profile, when it is opened. Arabic needs TMDB's
     * information, so it is turned on for that profile; English leaves it as it is.
     */
    private suspend fun applyLanguageToProfile() {
        val choice = CleanStreamLanguage.choice(context) ?: return
        val settings = tmdbSettingsDataStore.settings.first()
        if (!settings.language.startsWith(choice)) tmdbSettingsDataStore.setLanguage(choice)
        if (choice == "ar" && !settings.enabled) tmdbSettingsDataStore.setEnabled(true)
    }

    private fun serverUrl(): String = CleanStreamSettings.config(context).value.serverUrl.trimEnd('/')

    /**
     * Once per add-on list (the main one, or a profile with its own): add the Nuvio Clean
     * add-on when that list doesn't have it. A viewer who removes it later keeps it removed.
     */
    private suspend fun addAddonOnceForProfile(profileId: Int) {
        val profile = profileManager.profiles.value.firstOrNull { it.id == profileId }
        val storeKey = if (profile?.usesPrimaryAddons == true) 1 else profileId
        val key = "addon_added_for_list_v1_$storeKey"
        if (prefs.getBoolean(key, false)) return
        // A brand-new profile's list may still be loading (or empty): adding is safe
        // either way, because the same address is never added twice.
        val installed = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
            addonRepository.getInstalledAddons().first { it.isNotEmpty() }
        }.orEmpty()
        if (installed.none { it.id == ADDON_ID }) {
            addonRepository.addAddon(serverUrl())
            Log.i(TAG, "CleanStream add-on added to profile $profileId's add-ons")
        }
        prefs.edit().putBoolean(key, true).apply()
    }

    private suspend fun addAddonOnce() {
        if (prefs.getBoolean(KEY_ADDON_DONE, false)) return
        val installed = addonRepository.getInstalledAddons().first()
        if (installed.none { it.id == ADDON_ID }) {
            addonRepository.addAddon(serverUrl())
            Log.i(TAG, "CleanStream add-on added")
        }
        prefs.edit().putBoolean(KEY_ADDON_DONE, true).apply()
    }

    /**
     * On every start: the CleanStream add-on must be this app's own skip server, with its
     * current list of rows. A TV could keep an add-on from an older address, or a saved
     * copy of an old row list (refreshed only every 6 hours, and never when that address
     * fails), so new rows such as "Marked, not confirmed yet" never appeared. Here the
     * row list is fetched straight away, and an add-on from another address that can't
     * be loaded, or that isn't this server, is replaced by this server's.
     */
    private suspend fun keepAddonCurrent() {
        val ours = serverUrl()
        val installed = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
            addonRepository.getInstalledAddons().first { list -> list.isNotEmpty() }
        } ?: return
        val clean = installed.filter { it.id == ADDON_ID }
        if (clean.isEmpty()) return
        fun isOurs(url: String) = url.trim().lowercase().startsWith(ours.lowercase())

        var keepsOurs = false
        for (addon in clean) {
            val loaded = addonRepository.fetchAddon(addon.baseUrl)
            if (isOurs(addon.baseUrl) && loaded is com.nuvio.tv.core.network.NetworkResult.Success) {
                keepsOurs = true
                Log.i(TAG, "CleanStream rows refreshed: ${loaded.data.catalogs.size}")
            }
        }
        if (keepsOurs) return

        // None of the installed CleanStream add-ons is this server, or it can't be loaded:
        // use this server's own address instead
        addonRepository.addAddon(ours)
        addonRepository.fetchAddon(ours)
        clean.filterNot { it.baseUrl.trim().trimEnd('/').equals(ours, ignoreCase = true) }
            .forEach { addonRepository.removeAddon(it.baseUrl) }
        Log.i(TAG, "CleanStream add-on moved to the app's skip server")
    }

    /**
     * Ask once per add-on set whether to add the owner's starter add-ons (see
     * CleanStreamStarterAddons). Profiles that share the main profile's add-ons
     * share its answer.
     */
    private suspend fun offerStarterAddons(profileId: Int) {
        CleanStreamStarterAddons.clear()
        val profile = profileManager.profiles.value.firstOrNull { it.id == profileId }
        val storeKey = if (profile?.usesPrimaryAddons == true) 1 else profileId
        if (CleanStreamStarterAddons.wasAsked(context, storeKey)) return
        val installed = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
            addonRepository.getInstalledAddons().first { it.isNotEmpty() }
        }.orEmpty()
        CleanStreamStarterAddons.check(context, storeKey, installed.map { it.baseUrl })
    }

    private suspend fun importCollectionOnce(profileId: Int) {
        val key = KEY_COLLECTION_DONE_PREFIX + profileId
        if (prefs.getBoolean(key, false)) return

        val json = download("${serverUrl()}/collection.json") ?: return // retry on next start
        val imported = collectionsDataStore.importFromJson(json)
        if (imported.isEmpty()) return

        val current = collectionsDataStore.getCurrentCollections()
        val existingIds = current.map { it.id }.toSet()
        val added = imported.filter { it.id !in existingIds }
        if (added.isNotEmpty()) {
            collectionsDataStore.setCollections(current + added)
            Log.i(TAG, "Imported ${added.size} CleanStream collections")
        }
        prefs.edit().putBoolean(key, true).apply()
    }

    /**
     * The collection is imported once per profile, so folders the server adds later
     * (such as "Marked, Not Confirmed Yet") would never arrive. This adds each new
     * folder once, in its place in the server's order. A folder the viewer removes is
     * not added again, and the viewer's own changes are kept.
     */
    private suspend fun addNewCollectionFolders(profileId: Int) {
        if (!prefs.getBoolean(KEY_COLLECTION_DONE_PREFIX + profileId, false)) return
        val json = download("${serverUrl()}/collection.json") ?: return // retry on next start
        val server = collectionsDataStore.importFromJson(json)
        if (server.isEmpty()) return
        val serverFolderIds = server.flatMap { c -> c.folders.map { it.id } }.toSet()

        val offeredKey = KEY_FOLDERS_OFFERED_PREFIX + profileId
        val offered = prefs.getStringSet(offeredKey, null)?.toMutableSet()
            ?: (serverFolderIds - FOLDERS_NEW_SINCE_V1).toMutableSet()

        // Folders already given the server's picture once (a viewer who removes it keeps it removed)
        val picturedKey = "collection_folders_pictured_v1_$profileId"
        val pictured = prefs.getStringSet(picturedKey, emptySet())!!.toMutableSet()

        val current = collectionsDataStore.getCurrentCollections()
        var changed = false
        val updated = current.map { mine ->
            val theirs = server.firstOrNull { it.id == mine.id } ?: return@map mine
            val folders = mine.folders.toMutableList()
            // A picture the server added later (directors' photos) reaches folders this
            // profile already has, unless the viewer gave the folder a picture of their own
            folders.forEachIndexed { index, folder ->
                val serverFolder = theirs.folders.firstOrNull { it.id == folder.id } ?: return@forEachIndexed
                val photo = serverFolder.coverImageUrl
                if (!photo.isNullOrBlank() && folder.coverImageUrl.isNullOrBlank() && folder.id !in pictured) {
                    folders[index] = folder.copy(coverImageUrl = photo, tileShape = serverFolder.tileShape)
                    pictured += folder.id
                    changed = true
                }
            }
            theirs.folders.forEachIndexed { index, folder ->
                if (folder.id in offered || folders.any { it.id == folder.id }) return@forEachIndexed
                // After the folder that comes before it on the server, else at the start
                val before = theirs.folders.take(index).map { it.id }
                val at = folders.indexOfLast { it.id in before } + 1
                folders.add(at, folder)
                changed = true
                Log.i(TAG, "Added the new folder ${folder.title} to ${mine.title}")
            }
            if (folders == mine.folders) mine else mine.copy(folders = folders)
        }
        if (changed) collectionsDataStore.setCollections(updated)
        offered += serverFolderIds
        prefs.edit().putStringSet(offeredKey, offered).putStringSet(picturedKey, pictured).apply()
    }

    private fun download(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "NuvioTv-Clean")
            if (connection.responseCode != 200) null
            else connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "Download failed for $url: ${e.message}")
            null
        } finally {
            connection.disconnect()
        }
    }
}
