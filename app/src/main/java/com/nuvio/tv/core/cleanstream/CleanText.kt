package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: the player's Nuvio Clean texts in English or Arabic
 * (Settings > Nuvio Clean > Language).
 */
object CleanText {
    val arabic: Boolean get() = CleanStreamSettings.current.arabic

    /** The English or the Arabic text, as chosen in settings. */
    fun t(en: String, ar: String): String = if (arabic) ar else en

    /**
     * A short name for the kind of scene ("Nudity", "Kissing"...), from the
     * server's category; kissing is told apart from other sexual content by
     * the description.
     */
    fun kind(category: String, description: String = ""): String = when (category.lowercase()) {
        "sex" -> if (description.contains("kiss", ignoreCase = true)) t("Kissing", "تقبيل") else t("Sexual content", "مشهد جنسي")
        "nudity" -> t("Nudity", "عري")
        "violence" -> t("Violence", "عنف")
        "language" -> t("Language", "ألفاظ")
        "drugs" -> t("Drugs / alcohol", "مخدرات / كحول")
        "fear" -> t("Frightening", "مشهد مخيف")
        "discrimination" -> t("Hate", "كراهية")
        else -> t("Scene", "مشهد")
    }

    /** "1 scene" / "5 scenes" in the chosen language. */
    fun scenes(count: Int): String =
        if (arabic) (if (count == 1) "مشهد واحد" else if (count == 2) "مشهدان" else "$count مشاهد")
        else "$count scene${if (count == 1) "" else "s"}"
}
