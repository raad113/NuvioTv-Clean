package com.nuvio.tv.core.cleanstream

import android.content.Context
import com.nuvio.tv.LocaleCache
import com.nuvio.tv.domain.model.Addon

/**
 * NuvioTv-Clean: one language choice for the whole app (the owner's request, December
 * 2026): English or Arabic, asked once at the first start and changeable in Settings >
 * Nuvio Clean. It sets
 *  - Nuvio's own app language (menus and settings; the same setting as Appearance >
 *    Language, "app_locale"/"locale_tag"),
 *  - Nuvio Clean's own texts (CleanStreamSettings.arabic),
 *  - the language of films' and shows' information from TMDB (titles, descriptions),
 *    applied to each profile when it is opened (CleanStreamFirstRun), and
 *  - the names of the Nuvio Clean rows (translated here, by catalog id).
 * The app restarts its screen so everything is drawn in the new language.
 */
object CleanStreamLanguage {
    private const val PREFS = "clean_stream_language"
    private const val KEY_CHOICE = "choice" // "en" | "ar"
    private const val KEY_ASKED = "asked_v1"

    /** "en", "ar", or null when never chosen. */
    fun choice(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CHOICE, null)

    /** True once the first-start question was answered (or the language was chosen in Settings). */
    fun wasAsked(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED, false)

    /** Apply [arabic]; the caller recreates the screen afterwards. */
    fun set(context: Context, arabic: Boolean) {
        val tag = if (arabic) "ar" else "en"
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_CHOICE, tag).putBoolean(KEY_ASKED, true).apply()
        // Nuvio's own app language (the Appearance > Language setting)
        context.applicationContext.getSharedPreferences("app_locale", Context.MODE_PRIVATE)
            .edit().putString("locale_tag", tag).apply()
        LocaleCache.localeTag = tag
        // Nuvio Clean's texts
        CleanStreamSettings.setArabic(arabic)
        // Films' information for the open profile (CleanStreamFirstRun listens)
        _changes.tryEmit(tag)
    }

    private val _changes = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** The language just chosen ("en" / "ar"). */
    val changes: kotlinx.coroutines.flow.SharedFlow<String> = _changes

    /** A profile's own language (chosen when it was created, or in Settings while it was open). */
    fun setForProfile(context: Context, profileId: Int, arabic: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("profile_lang_$profileId", if (arabic) "ar" else "en").apply()
    }

    private val _recreate = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The screen must be drawn again in another language (MainActivity listens). */
    val recreateRequests: kotlinx.coroutines.flow.SharedFlow<Unit> = _recreate

    /**
     * When a profile opens: switch the app to its own language if it has one and it
     * differs from the language in use (the screen is drawn again).
     */
    fun applyForProfile(context: Context, profileId: Int) {
        val own = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("profile_lang_$profileId", null) ?: return
        if (own == choice(context)) return
        set(context, own == "ar")
        _recreate.tryEmit(Unit)
    }

    /** The first-start question: remember that it was asked even if dismissed. */
    fun markAsked(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ASKED, true).apply()
    }

    private val ARABIC_ROW_NAMES = mapOf(
        "cleanstream-popular" to "نظيف وجاهز",
        "cleanstream-recent" to "نوفيو كلين - أُضيف مؤخراً",
        "cleanstream-marked" to "نوفيو كلين - حدّدها المشاهدون، بانتظار التحقق",
        "cleanstream-unconfirmed" to "نوفيو كلين - مستوردة، لم تُراجع بعد",
        "cleanstream-year" to "نوفيو كلين - حسب السنة",
        "cleanstream-all" to "نوفيو كلين - كل الأفلام",
        "cleanstream-series" to "نوفيو كلين - المسلسلات",
        "cleanstream-digital" to "إصدارات رقمية جديدة",
        "cleanstream-discover" to "نوفيو كلين - اكتشف",
    )

    /** The Nuvio Clean add-on with its row names in Arabic when Arabic is chosen. */
    fun localize(addon: Addon): Addon {
        if (addon.id != CleanStreamFirstRun.ADDON_ID || !CleanStreamSettings.current.arabic) return addon
        return addon.copy(catalogs = addon.catalogs.map { c -> ARABIC_ROW_NAMES[c.id]?.let { c.copy(name = it) } ?: c })
    }
}
