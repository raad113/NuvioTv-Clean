package com.nuvio.tv.core.cleanstream

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * NuvioTv-Clean: the Schedule (the owner's request, December 2026, after the "Agenda"
 * of nuvio-native-legacy). When the next episode of each followed show comes out, and
 * when followed films come out digitally; grouped as a timeline and a month view, with
 * reminders shown on Home on the day (a TV app gets no notifications while closed).
 * No Android code: tested by CleanStreamScheduleRulesTest.
 */
object CleanStreamScheduleRules {

    enum class Kind { EPISODE, PREMIERE, DIGITAL, RELEASE, CINEMA, NO_DATE, ENDED }

    /** Timeline groups, in the order they are shown. */
    enum class Group { JUST_OUT, TODAY, TOMORROW, THIS_WEEK, LATER, NO_DATE, ENDED }

    data class Entry(
        /** The id the rest of the app knows the title by (usually tt1234567). */
        val id: String,
        /** "series" or "movie". */
        val type: String,
        val title: String,
        val poster: String? = null,
        val backdrop: String? = null,
        /** Picture of the episode itself, when TMDB has one. */
        val still: String? = null,
        val network: String? = null,
        val kind: Kind,
        /** yyyy-MM-dd of the episode or release; null when not announced. */
        val date: String? = null,
        val season: Int? = null,
        val episode: Int? = null,
        val episodeName: String? = null,
        val overview: String? = null,
        /** TMDB episode_type: "finale", "mid_season", "premiere"... */
        val episodeType: String? = null,
        val runtime: Int? = null,
        val addonBaseUrl: String? = null,
        /**
         * A show's episode that came out in the last few days when the entry already shows the
         * next one (the reminders window keeps it for 3 days; TMDB moves on the day after).
         */
        val latest: Entry? = null,
        /** The episode's own story (not the show's), for the reminders window's one line. */
        val episodeOverview: String? = null,
    ) {
        val episodeCode: String? get() = if (season != null && episode != null) "S${season}E$episode" else null
    }

    private fun parse(date: String?): LocalDate? =
        date?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)) }.getOrNull() }

    /** Days from [today] to [date] (0 today, 1 tomorrow, negative past), or null. */
    fun daysUntil(date: String?, today: LocalDate): Long? = parse(date)?.let { ChronoUnit.DAYS.between(today, it) }

    fun group(entry: Entry, today: LocalDate): Group {
        if (entry.kind == Kind.ENDED) return Group.ENDED
        val days = daysUntil(entry.date, today) ?: return Group.NO_DATE
        return when {
            days < 0 -> Group.JUST_OUT
            days == 0L -> Group.TODAY
            days == 1L -> Group.TOMORROW
            days <= 7L -> Group.THIS_WEEK
            else -> Group.LATER
        }
    }

    /** Timeline order: by group, then date (recent first among the ones just out), then title. */
    fun sorted(entries: List<Entry>, today: LocalDate): List<Entry> =
        entries.sortedWith(
            compareBy<Entry> { group(it, today).ordinal }
                .thenBy {
                    val d = daysUntil(it.date, today) ?: Long.MAX_VALUE
                    if (d < 0) -d else d
                }
                .thenBy { it.title.lowercase() }
        )

    /**
     * What a show waits for. [status] is TMDB's ("Returning Series", "Ended", "Canceled"...),
     * [next]/[last] the dates of the next and last episode. Returns the kind and whether
     * the next (true) or last (false) episode is the one to show.
     */
    fun showKind(status: String?, firstAirDate: String?, next: String?, last: String?, today: LocalDate): Pair<Kind, Boolean> {
        val s = status?.lowercase().orEmpty()
        val nextDays = daysUntil(next, today)
        val lastDays = daysUntil(last, today)
        val firstDays = daysUntil(firstAirDate, today)
        return when {
            firstDays != null && firstDays > 0 -> Kind.PREMIERE to true
            nextDays != null && nextDays >= 0 -> Kind.EPISODE to true
            // Aired in the last week: shown as "just out", with that episode
            lastDays != null && lastDays in -7..-1 -> Kind.EPISODE to false
            s.startsWith("ended") || s.startsWith("cancel") -> Kind.ENDED to false
            else -> Kind.NO_DATE to false
        }
    }

    /** One release of a film (TMDB release_dates: type 1 premiere, 2-3 cinema, 4 digital, 5 disc, 6 TV). */
    data class Release(val region: String, val type: Int, val date: String)

    /**
     * What a followed film waits for: (RELEASE, first date) when not out at all,
     * (DIGITAL, date) when out in cinemas with a digital date ahead (or out digitally
     * in the last week), (CINEMA, null) in cinemas without one; null once it is out at
     * home. The [region]'s own dates come first.
     */
    fun movieUpcoming(releases: List<Release>, today: LocalDate, region: String = "US"): Pair<Kind, String?>? {
        val valid = releases.filter { parse(it.date) != null }
        if (valid.isEmpty()) return null
        val regional = valid.filter { it.region.equals(region, true) }
        val base = regional.ifEmpty { valid }
        val public = base.filter { it.type != 1 }.ifEmpty { base }
        val dates = public.mapNotNull { parse(it.date) }
        if (dates.none { !it.isAfter(today) }) {
            return Kind.RELEASE to dates.minOrNull()?.toString()
        }
        val digital = homeDate(base, valid)
        return when {
            digital != null && digital.isAfter(today) -> Kind.DIGITAL to digital.toString()
            digital != null && ChronoUnit.DAYS.between(digital, today) <= 7 -> Kind.DIGITAL to digital.toString()
            digital != null -> null
            // Out in cinemas for over 4 months without a digital date: treat as out
            dates.minOrNull()?.let { ChronoUnit.DAYS.between(it, today) > 120 } == true -> null
            else -> Kind.CINEMA to null
        }
    }

    /**
     * For a film TMDB already counts as out at home: since when (its digital date, else its first
     * public date in the region), so a reminded film stays in the Schedule until an add-on has it.
     */
    fun outAtHomeSince(releases: List<Release>, region: String = "US"): String? {
        val valid = releases.filter { parse(it.date) != null }
        val base = valid.filter { it.region.equals(region, true) }.ifEmpty { valid }
        val digital = homeDate(base, valid)
        return (digital ?: base.filter { it.type != 1 }.mapNotNull { parse(it.date) }.minOrNull())?.toString()
    }

    /**
     * When a film is out at home: the region's digital date, else the earliest digital date of any
     * country, else the region's disc date, else any country's (the owner, December 2026: a film out
     * at home was missed because TMDB had no US digital date, only other countries' or a disc date).
     */
    private fun homeDate(base: List<Release>, all: List<Release>): LocalDate? {
        fun earliest(list: List<Release>, type: Int) = list.filter { it.type == type }.mapNotNull { parse(it.date) }.minOrNull()
        return earliest(base, 4) ?: earliest(all, 4) ?: earliest(base, 5) ?: earliest(all, 5)
    }

    /**
     * A film is out at home once its digital date has come (today or before); in cinemas only, or
     * with the date still ahead, it is not (the owner: "after the date of digital release, not
     * before"; add-ons are not asked, the owner's choice after build 275).
     */
    fun outAtHome(entry: Entry, today: LocalDate): Boolean =
        entry.type == "movie" && entry.kind == Kind.DIGITAL && (daysUntil(entry.date, today)?.let { it <= 0 } ?: false)

    /** A reminder can be set while the date is still ahead (or today). */
    fun canRemind(entry: Entry, today: LocalDate): Boolean =
        entry.kind != Kind.ENDED && (daysUntil(entry.date, today)?.let { it >= 0 } ?: (entry.kind == Kind.NO_DATE || entry.kind == Kind.CINEMA))

    /** The key a shown reminder is remembered by: the title and the date, so a new episode is shown again. */
    fun noticeKey(entry: Entry): String = "${entry.id}|${entry.date}"

    /**
     * Reminders whose day has come (today, or up to 3 days ago when the TV was off)
     * and that were not shown yet.
     */
    fun dueReminders(entries: List<Entry>, reminders: Set<String>, shown: Set<String>, today: LocalDate): List<Entry> =
        entries.filter { e ->
            e.id in reminders && e.kind != Kind.ENDED &&
                (daysUntil(e.date, today)?.let { it in -3..0 } ?: false) &&
                noticeKey(e) !in shown
        }

    /**
     * One line of the reminders window: [reminder] true when the viewer asked for it; [atHome] set
     * for a reminded film whose digital (at home) date has come: for 3 days, or until opened or closed.
     */
    data class Notice(val entry: Entry, val reminder: Boolean, val atHome: Boolean = false) {
        val key: String get() = if (atHome) "${entry.id}|athome" else noticeKey(entry)
    }

    /** How long an item stays in the reminders window after its day: today and 3 days back. */
    const val NOTICE_DAYS = 3L

    /**
     * The reminders window (the owner's choice, December 2026): reminders whose day has come
     * and new episodes of followed shows out in the last [NOTICE_DAYS] days, without the ones
     * the viewer closed ([dismissed] keys). Newest first, reminders before plain new episodes
     * on the same day.
     */
    fun notices(
        entries: List<Entry>,
        reminders: Set<String>,
        dismissed: Set<String>,
        today: LocalDate,
    ): List<Notice> =
        entries.flatMap { listOfNotNull(it, it.latest) }.distinctBy { noticeKey(it) }.mapNotNull { e ->
            if (e.kind == Kind.ENDED) return@mapNotNull null
            // A followed film (in the Library, reminder or not; the owner after build 277) comes on
            // its digital (at home) date, never before, and stays for 3 days or until opened
            // (the owner, December 2026), highlighted as released
            if (e.type == "movie") {
                if (!outAtHome(e, today)) return@mapNotNull null
                if ((daysUntil(e.date, today) ?: 0L) < -NOTICE_DAYS) return@mapNotNull null
                val notice = Notice(e, e.id in reminders, atHome = true)
                return@mapNotNull if (notice.key in dismissed) null else notice
            }
            val days = daysUntil(e.date, today) ?: return@mapNotNull null
            if (days !in -NOTICE_DAYS..0) return@mapNotNull null
            if (noticeKey(e) in dismissed) return@mapNotNull null
            val reminded = e.id in reminders
            val newEpisode = e.type == "series" && (e.kind == Kind.EPISODE || e.kind == Kind.PREMIERE)
            if (reminded || newEpisode) Notice(e, reminded) else null
        }.sortedWith(
            compareBy<Notice> { if (it.atHome) 0 else 1 }
                .thenBy { -(daysUntil(it.entry.date, today) ?: 0) }
                .thenBy { if (it.reminder) 0 else 1 }
                .thenBy { it.entry.title.lowercase() }
        )

    /**
     * The reminders window's Schedule part (the owner, December 2026: "let it show what is in the
     * Schedule itself"): every followed title with a date from tomorrow on (today's are new items),
     * shows and films, soonest first, as in the Schedule; titles without a date and ended shows
     * are left out.
     */
    fun upcoming(entries: List<Entry>, reminders: Set<String>, today: LocalDate): List<Notice> =
        entries.mapNotNull { e ->
            if (e.kind == Kind.ENDED) return@mapNotNull null
            val days = daysUntil(e.date, today) ?: return@mapNotNull null
            if (days < 1) return@mapNotNull null
            Notice(e, e.id in reminders)
        }.sortedWith(
            compareBy<Notice> { daysUntil(it.entry.date, today) ?: 0 }
                .thenBy { if (it.reminder) 0 else 1 }
                .thenBy { it.entry.title.lowercase() }
        )

    /** The days of [month] as a 6 x 7 grid starting on Sunday; null outside the month. */
    fun monthGrid(year: Int, month: Int): List<LocalDate?> {
        val first = LocalDate.of(year, month, 1)
        val lead = first.dayOfWeek.value % 7 // Sunday 0 ... Saturday 6
        return (0 until 42).map { i ->
            val day = i - lead + 1
            if (day in 1..first.lengthOfMonth()) first.withDayOfMonth(day) else null
        }
    }
}
