package com.nuvio.tv.ui.screens.schedule

import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Entry
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Group
import com.nuvio.tv.core.cleanstream.CleanStreamScheduleRules.Kind
import com.nuvio.tv.core.cleanstream.CleanText
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** NuvioTv-Clean: the Schedule's texts, in English or Arabic (CleanText). */
internal object ScheduleText {
    private val locale: Locale get() = if (CleanText.arabic) Locale("ar") else Locale.ENGLISH

    fun monthName(month: Int): String =
        java.time.Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale)

    fun weekdayShort(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)

    fun weekdayLong(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)

    fun fullDate(date: LocalDate, today: LocalDate): String {
        val base = "${weekdayLong(date)} ${date.dayOfMonth} ${monthName(date.monthValue)}"
        return if (date.year == today.year) base else "$base ${date.year}"
    }

    /** "Today", "Tomorrow", "In 5 days", "3 days ago", "On Friday 18 December". */
    fun relative(dateIso: String?, today: LocalDate): String? {
        val days = CleanStreamScheduleRules.daysUntil(dateIso, today) ?: return null
        val date = LocalDate.parse(dateIso!!.substring(0, 10))
        return when {
            days == 0L -> CleanText.t("Today", "اليوم")
            days == 1L -> CleanText.t("Tomorrow", "غداً")
            days == -1L -> CleanText.t("Yesterday", "أمس")
            days < 0 -> CleanText.t("${-days} days ago", "قبل ${com.nuvio.tv.core.cleanstream.CleanStreamBadges.arabicDays(-days)}")
            days <= 7 -> CleanText.t("In $days days · ${weekdayLong(date)}", "بعد ${com.nuvio.tv.core.cleanstream.CleanStreamBadges.arabicDays(days)} · ${weekdayLong(date)}")
            else -> CleanText.t("On ${fullDate(date, today)}", "في ${fullDate(date, today)}")
        }
    }

    /** The main "when" line of an entry. */
    fun whenLine(entry: Entry, today: LocalDate): String {
        val rel = relative(entry.date, today)
        return when (entry.kind) {
            Kind.EPISODE -> if ((CleanStreamScheduleRules.daysUntil(entry.date, today) ?: 0) < 0)
                CleanText.t("Out · $rel", "صدرت · $rel") else rel ?: ""
            Kind.PREMIERE -> CleanText.t("Premieres · ${rel ?: "date not announced"}", "العرض الأول · ${rel ?: "لم يُعلن الموعد"}")
            Kind.DIGITAL -> if ((CleanStreamScheduleRules.daysUntil(entry.date, today) ?: 0) < 0)
                CleanText.t("Out at home · $rel", "متاح للمشاهدة المنزلية · $rel")
                else CleanText.t("At home · $rel", "للمشاهدة المنزلية · $rel")
            Kind.RELEASE -> CleanText.t("Out in cinemas · ${rel ?: ""}", "في السينما · ${rel ?: ""}")
            Kind.CINEMA -> CleanText.t("In cinemas now · home date not announced", "في السينما الآن · لم يُعلن موعد المشاهدة المنزلية")
            Kind.NO_DATE -> CleanText.t("Next episode not announced yet", "لم يُعلن موعد الحلقة القادمة بعد")
            Kind.ENDED -> CleanText.t("The show has ended", "انتهى المسلسل")
        }
    }

    fun episodeLine(entry: Entry): String? {
        val code = entry.episodeCode ?: return null
        return listOfNotNull(code, entry.episodeName).joinToString(" · ")
    }

    fun episodeTypeTag(entry: Entry): String? = when (entry.episodeType) {
        "finale" -> CleanText.t("Season finale", "ختام الموسم")
        "mid_season" -> CleanText.t("Mid-season finale", "منتصف الموسم")
        "premiere" -> CleanText.t("Season premiere", "بداية الموسم")
        else -> null
    }

    fun groupTitle(group: Group): String = when (group) {
        Group.JUST_OUT -> CleanText.t("Out this week", "صدر هذا الأسبوع")
        Group.TODAY -> CleanText.t("Today", "اليوم")
        Group.TOMORROW -> CleanText.t("Tomorrow", "غداً")
        Group.THIS_WEEK -> CleanText.t("This week", "هذا الأسبوع")
        Group.LATER -> CleanText.t("Later", "لاحقاً")
        Group.NO_DATE -> CleanText.t("Date not announced", "لم يُعلن الموعد")
        Group.ENDED -> CleanText.t("Ended", "انتهت")
    }
}
