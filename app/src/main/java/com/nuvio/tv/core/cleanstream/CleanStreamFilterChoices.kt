package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: the "What to skip" choices of a profile (the owner's request, December
 * 2026), asked in Create Profile, once on Home for profiles made before, and in Settings.
 * Each kind is Skip (skipped by itself), Ask (the scene card asks "Skip?") or Allow;
 * strong language is Mute or Allow. They are saved as the profile's filter levels (what
 * the server sends) plus the kinds the card asks about:
 *
 * - Kissing is category "sex" with severity "low", so the Sex filter is High while
 *   kissing isn't allowed, Medium when only kissing is allowed, Off when sex scenes are.
 * - The other kinds: Skip and Ask keep the level the profile had when it was already on
 *   (else its default, at least Medium); Allow is Off.
 *
 * No Android code: tested by CleanStreamFilterChoicesTest.
 */
object CleanStreamFilterChoices {

    enum class Kind(val category: String) {
        KISSING("sex"), SEX("sex"), NUDITY("nudity"), VIOLENCE("violence"),
        LANGUAGE("language"), DRUGS("drugs"), FEAR("fear");

        /** Strong language is muted, never skipped or asked about. */
        val canAsk: Boolean get() = this != LANGUAGE
    }

    enum class Mode { SKIP, ASK, ALLOW }

    /** Level keys "off" < "low" < "medium" < "high". */
    private val rank = mapOf("off" to 0, "low" to 1, "medium" to 2, "high" to 3)

    /**
     * A new profile's choices: children's and family profiles skip, adults are asked
     * (the scene card); strong language is muted; drugs and frightening scenes allowed.
     */
    fun defaults(forAdults: Boolean): Map<Kind, Mode> = Kind.entries.associateWith { kind ->
        when (kind) {
            Kind.LANGUAGE -> Mode.SKIP
            Kind.DRUGS, Kind.FEAR -> Mode.ALLOW
            else -> if (forAdults) Mode.ASK else Mode.SKIP
        }
    }

    /** The kind of a scene from the server, or null when it fits none (then the profile's own way applies). */
    fun kindOf(category: String?, severity: String?): Kind? = when (category?.lowercase()) {
        "sex" -> if (severity.equals("low", true)) Kind.KISSING else Kind.SEX
        "nudity" -> Kind.NUDITY
        "violence" -> Kind.VIOLENCE
        "language", "profanity" -> Kind.LANGUAGE
        "drugs" -> Kind.DRUGS
        "fear" -> Kind.FEAR
        else -> null
    }

    /**
     * What a profile does now: from its levels (category key -> level key) and the kinds
     * the card asks about ([askKinds], Kind names).
     */
    fun fromSettings(levels: Map<String, String>, askKinds: Set<String>): Map<Kind, Mode> {
        val sex = rank[levels["sex"]] ?: 0
        return Kind.entries.associateWith { kind ->
            val on = when (kind) {
                Kind.SEX -> sex >= 1
                Kind.KISSING -> sex >= 3
                else -> (rank[levels[kind.category]] ?: 0) >= 1
            }
            when {
                !on -> Mode.ALLOW
                kind.canAsk && kind.name in askKinds -> Mode.ASK
                else -> Mode.SKIP
            }
        }
    }

    /** The levels to save. [current] keeps a filter's strictness; [defaultLevels] for one turned on. */
    fun toLevels(modes: Map<Kind, Mode>, current: Map<String, String>, defaultLevels: Map<String, String>): Map<String, String> =
        buildMap {
            fun on(kind: Kind) = (modes[kind] ?: Mode.ALLOW) != Mode.ALLOW
            put("sex", when {
                on(Kind.KISSING) -> "high"
                on(Kind.SEX) -> "medium"
                else -> "off"
            })
            Kind.entries.filter { it.category != "sex" }.forEach { kind ->
                val now = current[kind.category]
                put(kind.category, when {
                    !on(kind) -> "off"
                    (rank[now] ?: 0) >= 1 -> now!!
                    (rank[defaultLevels[kind.category]] ?: 0) >= 2 -> defaultLevels[kind.category]!!
                    else -> "medium"
                })
            }
        }

    /** The kinds the scene card asks about (Kind names). */
    fun askKinds(modes: Map<Kind, Mode>): Set<String> =
        modes.filter { (kind, mode) -> mode == Mode.ASK && kind.canAsk }.keys.map { it.name }.toSet()

    /**
     * Pressing OK on a kind: Skip -> Ask -> Allow -> Skip (language: Mute <-> Allow).
     * Kissing can only be skipped or asked while sex scenes are too: allowing sex scenes
     * allows kissing, and kissing turned on turns sex scenes on the same way.
     */
    fun next(modes: Map<Kind, Mode>, kind: Kind): Map<Kind, Mode> {
        val now = modes[kind] ?: Mode.ALLOW
        val mode = if (!kind.canAsk) {
            if (now == Mode.ALLOW) Mode.SKIP else Mode.ALLOW
        } else when (now) {
            Mode.SKIP -> Mode.ASK
            Mode.ASK -> Mode.ALLOW
            Mode.ALLOW -> Mode.SKIP
        }
        val out = modes.toMutableMap()
        out[kind] = mode
        if (kind == Kind.SEX && mode == Mode.ALLOW) out[Kind.KISSING] = Mode.ALLOW
        if (kind == Kind.KISSING && mode != Mode.ALLOW && (out[Kind.SEX] ?: Mode.ALLOW) == Mode.ALLOW) out[Kind.SEX] = mode
        return out
    }
}
