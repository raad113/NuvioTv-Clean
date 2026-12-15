package com.nuvio.tv.core.cleanstream

import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Entry
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Group
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Kind
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CleanStreamScheduleRulesTest {
    private val today = LocalDate.of(2026, 12, 5)
    private fun e(id: String, date: String?, kind: Kind = Kind.EPISODE, title: String = id) =
        Entry(id = id, type = "series", title = title, kind = kind, date = date)

    @Test fun groupsByHowSoon() {
        assertEquals(Group.TODAY, CleanStreamScheduleRules.group(e("a", "2026-12-05"), today))
        assertEquals(Group.TOMORROW, CleanStreamScheduleRules.group(e("a", "2026-12-06"), today))
        assertEquals(Group.THIS_WEEK, CleanStreamScheduleRules.group(e("a", "2026-12-12"), today))
        assertEquals(Group.LATER, CleanStreamScheduleRules.group(e("a", "2027-01-20"), today))
        assertEquals(Group.JUST_OUT, CleanStreamScheduleRules.group(e("a", "2026-12-02"), today))
        assertEquals(Group.NO_DATE, CleanStreamScheduleRules.group(e("a", null, Kind.NO_DATE), today))
        assertEquals(Group.ENDED, CleanStreamScheduleRules.group(e("a", null, Kind.ENDED), today))
    }

    @Test fun timelineOrder() {
        val list = CleanStreamScheduleRules.sorted(
            listOf(e("later", "2027-02-01"), e("ended", null, Kind.ENDED), e("out", "2026-12-03"),
                e("today", "2026-12-05"), e("week", "2026-12-09"), e("week2", "2026-12-07")),
            today,
        )
        assertEquals(listOf("out", "today", "week2", "week", "later", "ended"), list.map { it.id })
    }

    @Test fun showKinds() {
        assertEquals(Kind.EPISODE to true, CleanStreamScheduleRules.showKind("Returning Series", "2020-01-01", "2026-12-10", "2026-11-01", today))
        assertEquals(Kind.EPISODE to false, CleanStreamScheduleRules.showKind("Returning Series", "2020-01-01", null, "2026-12-01", today))
        assertEquals(Kind.NO_DATE to false, CleanStreamScheduleRules.showKind("Returning Series", "2020-01-01", null, "2026-06-01", today))
        assertEquals(Kind.ENDED to false, CleanStreamScheduleRules.showKind("Ended", "2020-01-01", null, "2025-06-01", today))
        assertEquals(Kind.PREMIERE to true, CleanStreamScheduleRules.showKind("In Production", "2027-03-01", "2027-03-01", null, today))
    }

    @Test fun filmReleases() {
        // Not out anywhere yet
        assertEquals(Kind.RELEASE to "2027-01-15",
            CleanStreamScheduleRules.movieUpcoming(listOf(Release("US", 3, "2027-01-15T00:00:00.000Z")), today))
        // In cinemas, digital date ahead
        assertEquals(Kind.DIGITAL to "2026-12-20",
            CleanStreamScheduleRules.movieUpcoming(listOf(Release("US", 3, "2026-11-01"), Release("US", 4, "2026-12-20")), today))
        // In cinemas, no digital date yet
        assertEquals(Kind.CINEMA to null,
            CleanStreamScheduleRules.movieUpcoming(listOf(Release("US", 3, "2026-11-20")), today))
        // Out digitally long ago
        assertNull(CleanStreamScheduleRules.movieUpcoming(listOf(Release("US", 3, "2026-01-01"), Release("US", 4, "2026-03-01")), today))
        // No US digital date: another country's digital date counts, then a disc date
        assertEquals(Kind.DIGITAL to "2026-12-03",
            CleanStreamScheduleRules.movieUpcoming(listOf(Release("US", 3, "2026-10-01"), Release("GB", 4, "2026-12-03"), Release("DE", 4, "2026-12-04")), today))
        assertEquals(Kind.DIGITAL to "2026-12-02",
            CleanStreamScheduleRules.movieUpcoming(listOf(Release("US", 3, "2026-10-01"), Release("US", 5, "2026-12-02")), today))
        // The US digital date still comes first
        assertEquals(Kind.DIGITAL to "2026-12-20",
            CleanStreamScheduleRules.movieUpcoming(listOf(Release("US", 3, "2026-11-01"), Release("US", 4, "2026-12-20"), Release("GB", 4, "2026-12-01")), today))
        // A festival premiere abroad doesn't count as out
        assertEquals(Kind.RELEASE to "2026-12-25",
            CleanStreamScheduleRules.movieUpcoming(listOf(Release("FR", 1, "2026-05-20"), Release("US", 3, "2026-12-25")), today))
    }

    @Test fun remindersComeOnceOnTheDay() {
        val show = e("tt1", "2026-12-05")
        val due = CleanStreamScheduleRules.dueReminders(listOf(show, e("tt2", "2026-12-05")), setOf("tt1"), emptySet(), today)
        assertEquals(listOf("tt1"), due.map { it.id })
        val shown = setOf(CleanStreamScheduleRules.noticeKey(show))
        assertTrue(CleanStreamScheduleRules.dueReminders(listOf(show), setOf("tt1"), shown, today).isEmpty())
        // A day not here yet
        assertTrue(CleanStreamScheduleRules.dueReminders(listOf(e("tt1", "2026-12-08")), setOf("tt1"), emptySet(), today).isEmpty())
        assertTrue(CleanStreamScheduleRules.canRemind(e("tt1", "2026-12-08"), today))
        assertFalse(CleanStreamScheduleRules.canRemind(e("tt1", "2026-12-01"), today))
    }

    @Test fun reminderWindowHasRemindersAndNewEpisodes() {
        val film = Entry(id = "tt9", type = "movie", title = "Film", kind = Kind.DIGITAL, date = "2026-12-05")
        val otherFilm = Entry(id = "tt8", type = "movie", title = "Other film", kind = Kind.DIGITAL, date = "2026-12-05")
        val list = CleanStreamScheduleRules.notices(
            listOf(
                e("tt1", "2026-12-03", title = "Old show"),   // new episode 2 days ago
                e("tt2", "2026-12-05", title = "Today show"), // new episode today
                e("tt3", "2026-12-01", title = "Too old"),    // 4 days ago: gone
                e("tt4", "2026-12-07", title = "Not yet"),    // still ahead
                e("tt5", "2026-12-05", kind = Kind.ENDED),
                film, otherFilm,
            ),
            reminders = setOf("tt9", "tt1"),
            dismissed = emptySet(),
            today = today,
        )
        // Released films first (followed films, reminder or not), then newest first
        assertEquals(listOf("tt9", "tt8", "tt2", "tt1"), list.map { it.entry.id })
        assertEquals(listOf(true, false, false, true), list.map { it.reminder })
    }

    @Test fun reminderWindowBringsAFilmOnItsDigitalDate() {
        val show = e("tt2", "2026-12-05", title = "Today show")
        // Out at home 2 days ago: it is there (3 days, or until opened or closed)
        val film = Entry(id = "tt9", type = "movie", title = "Film", kind = Kind.DIGITAL, date = "2026-12-03")
        val list = CleanStreamScheduleRules.notices(listOf(film, show), setOf("tt9"), emptySet(), today)
        assertEquals(listOf("tt9", "tt2"), list.map { it.entry.id })
        assertTrue(list[0].atHome)
        // ✕ closes it for good
        val closed = setOf(list[0].key)
        assertEquals(listOf("tt2"), CleanStreamScheduleRules.notices(listOf(film, show), setOf("tt9"), closed, today).map { it.entry.id })
        // Not before its digital date, and not while only in cinemas
        val early = film.copy(date = "2026-12-12")
        assertEquals(listOf("tt2"), CleanStreamScheduleRules.notices(listOf(early, show), setOf("tt9"), emptySet(), today).map { it.entry.id })
        val cinema = film.copy(kind = Kind.CINEMA, date = null)
        assertEquals(listOf("tt2"), CleanStreamScheduleRules.notices(listOf(cinema, show), setOf("tt9"), emptySet(), today).map { it.entry.id })
        val release = film.copy(kind = Kind.RELEASE, date = "2026-12-01")
        assertEquals(listOf("tt2"), CleanStreamScheduleRules.notices(listOf(release, show), setOf("tt9"), emptySet(), today).map { it.entry.id })
        // On the day itself it comes
        val onTheDay = film.copy(date = "2026-12-05")
        assertEquals(listOf("tt9", "tt2"), CleanStreamScheduleRules.notices(listOf(onTheDay, show), setOf("tt9"), emptySet(), today).map { it.entry.id })
        assertFalse(CleanStreamScheduleRules.outAtHome(early, today))
        assertTrue(CleanStreamScheduleRules.outAtHome(onTheDay, today))
        // A Library film without a reminder comes too
        assertEquals(listOf("tt9", "tt2"), CleanStreamScheduleRules.notices(listOf(film, show), emptySet(), emptySet(), today).map { it.entry.id })
        // 3 days after its date it is still there, 4 days after it is gone
        val threeDays = film.copy(date = "2026-12-02")
        assertEquals(listOf("tt9", "tt2"), CleanStreamScheduleRules.notices(listOf(threeDays, show), setOf("tt9"), emptySet(), today).map { it.entry.id })
        val fourDays = film.copy(date = "2026-12-01")
        assertEquals(listOf("tt2"), CleanStreamScheduleRules.notices(listOf(fourDays, show), setOf("tt9"), emptySet(), today).map { it.entry.id })
    }

    @Test fun outAtHomeSinceUsesTheDigitalDate() {
        val releases = listOf(Release("US", 3, "2026-08-01T00:00:00.000Z"), Release("US", 4, "2026-10-01T00:00:00.000Z"), Release("GB", 4, "2026-09-01"))
        assertEquals("2026-10-01", CleanStreamScheduleRules.outAtHomeSince(releases))
        assertEquals("2026-08-01", CleanStreamScheduleRules.outAtHomeSince(listOf(Release("US", 3, "2026-08-01"))))
        assertNull(CleanStreamScheduleRules.outAtHomeSince(emptyList()))
    }

    @Test fun reminderWindowForgetsClosedItems() {
        val show = e("tt1", "2026-12-05")
        val closed = setOf(CleanStreamScheduleRules.noticeKey(show))
        assertTrue(CleanStreamScheduleRules.notices(listOf(show), emptySet(), closed, today).isEmpty())
        // The next episode is a new item
        assertEquals(1, CleanStreamScheduleRules.notices(listOf(e("tt1", "2026-12-12").copy(latest = e("tt1", "2026-12-04"))), emptySet(), closed, today).size)
    }

    @Test fun reminderWindowKeepsLastEpisodeWhenTheNextIsKnown() {
        // TMDB already gives next week's episode; the one from yesterday stays in the window
        val show = e("tt1", "2026-12-11").copy(latest = e("tt1", "2026-12-04").copy(episode = 3))
        val list = CleanStreamScheduleRules.notices(listOf(show), emptySet(), emptySet(), today)
        assertEquals(listOf("2026-12-04"), list.map { it.entry.date })
    }

    @Test fun reminderWindowShowsTheScheduleFromTomorrow() {
        val film = Entry(id = "tt5", type = "movie", title = "Film", kind = Kind.DIGITAL, date = "2026-12-08")
        val list = CleanStreamScheduleRules.upcoming(
            listOf(
                e("tt1", "2026-12-09"), e("tt2", "2026-12-06"),
                e("tt3", "2026-12-05"), // today: a new item, not in this part
                e("tt4", "2027-02-13"), // far ahead: still in the Schedule
                e("tt7", "2026-12-07", kind = Kind.ENDED), e("tt8", null, kind = Kind.NO_DATE),
                film,
            ),
            setOf("tt5"),
            today,
        )
        assertEquals(listOf("tt2", "tt5", "tt1", "tt4"), list.map { it.entry.id })
        assertEquals(listOf(false, true, false, false), list.map { it.reminder })
    }

    @Test fun monthGridStartsOnSunday() {
        val grid = CleanStreamScheduleRules.monthGrid(2026, 12) // 1 Dec 2026 is a Tuesday
        assertEquals(42, grid.size)
        assertNull(grid[1])
        assertEquals(LocalDate.of(2026, 12, 1), grid[2])
        assertEquals(LocalDate.of(2026, 12, 31), grid[32])
    }
}
