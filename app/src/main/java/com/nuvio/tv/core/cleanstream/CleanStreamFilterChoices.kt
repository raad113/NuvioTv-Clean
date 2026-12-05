package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: the simple "What to skip" choices of a profile (the owner's request,
 * December 2026), asked in Create Profile and once on the first start for profiles made
 * before. Each one is Skip or Allow; they are saved as the profile's filter levels:
 *
 * - Kissing is category "sex" with severity "low", so "allow kissing, skip sex scenes"
 *   is the Sex filter at Medium (medium and strong scenes skipped), both skipped is High,
 *   sex scenes allowed is Off (kissing then is allowed too).
 * - The other kinds: Skip keeps the level the profile had when it was already on (else
 *   its default, at least Medium), Allow is Off.
 *
 * No Android code: tested by CleanStreamFilterChoicesTest.
 */
object CleanStreamFilterChoices {

    enum class Kind(val category: String) {
        KISSING("sex"), SEX("sex"), NUDITY("nudity"), VIOLENCE("violence"),
        LANGUAGE("language"), DRUGS("drugs"), FEAR("fear"),
    }

    /** The kinds a new profile skips until someone chooses (drugs and frightening scenes are allowed). */
    val defaults: Set<Kind> = setOf(Kind.KISSING, Kind.SEX, Kind.NUDITY, Kind.VIOLENCE, Kind.LANGUAGE)

    /** Level keys "off" < "low" < "medium" < "high". */
    private val rank = mapOf("off" to 0, "low" to 1, "medium" to 2, "high" to 3)

    /** What a profile skips now, read from its levels (category key -> level key). */
    fun fromLevels(levels: Map<String, String>): Set<Kind> = buildSet {
        val sex = rank[levels["sex"]] ?: 0
        if (sex >= 1) add(Kind.SEX)
        if (sex >= 3) add(Kind.KISSING)
        Kind.entries.filter { it.category != "sex" }.forEach { kind ->
            if ((rank[levels[kind.category]] ?: 0) >= 1) add(kind)
        }
    }

    /**
     * The levels to save for [skip]. [current] are the profile's levels now, so a filter
     * already on keeps its strictness; [defaultLevels] are used for a filter turned on.
     */
    fun toLevels(skip: Set<Kind>, current: Map<String, String>, defaultLevels: Map<String, String>): Map<String, String> =
        buildMap {
            put("sex", when {
                Kind.SEX in skip && Kind.KISSING in skip -> "high"
                Kind.SEX in skip -> "medium"
                else -> "off"
            })
            Kind.entries.filter { it.category != "sex" }.forEach { kind ->
                val now = current[kind.category]
                put(kind.category, when {
                    kind !in skip -> "off"
                    (rank[now] ?: 0) >= 1 -> now!!
                    (rank[defaultLevels[kind.category]] ?: 0) >= 2 -> defaultLevels[kind.category]!!
                    else -> "medium"
                })
            }
        }

    /**
     * Turning one kind on or off. Kissing can only be skipped while sex scenes are, so
     * allowing sex scenes allows kissing, and skipping kissing skips sex scenes.
     */
    fun toggle(skip: Set<Kind>, kind: Kind): Set<Kind> {
        val on = kind !in skip
        val next = if (on) skip + kind else skip - kind
        return when {
            kind == Kind.SEX && !on -> next - Kind.KISSING
            kind == Kind.KISSING && on -> next + Kind.SEX
            else -> next
        }
    }
}
