package com.islamnotify.calendar.domain

import com.islamnotify.calendar.domain.model.CalendarDay
import com.islamnotify.calendar.domain.model.CalendarMode
import com.islamnotify.calendar.domain.model.CalendarMonth
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Builds calendar pages. Pages are numbered from 0 so they map directly onto a pager:
 * - Hijri mode: page 0 is Muharram [HijriCalendar.FIRST_YEAR], one page per Hijri month.
 * - Gregorian mode: page 0 is the first Gregorian month fully inside the supported Hijri range.
 */
object MonthBuilder {

    const val CELLS = 42 // 6 weeks, so every page has the same height

    private const val HIJRI_PAGES = (HijriCalendar.LAST_YEAR - HijriCalendar.FIRST_YEAR + 1) * 12

    private val firstGregorian: YearMonth =
        YearMonth.from(HijriCalendar.monthStart(HijriCalendar.FIRST_YEAR, 1, 0)).plusMonths(1)
    private val lastGregorian: YearMonth =
        YearMonth.from(HijriCalendar.monthStart(HijriCalendar.LAST_YEAR, 12, 0)).minusMonths(1)

    fun pageCount(mode: CalendarMode): Int = when (mode) {
        CalendarMode.HIJRI -> HIJRI_PAGES
        CalendarMode.GREGORIAN -> ChronoUnit.MONTHS.between(firstGregorian, lastGregorian).toInt() + 1
    }

    /** The page that contains [date], clamped to the supported range. */
    fun pageOf(mode: CalendarMode, date: LocalDate, offset: Int): Int {
        val page = when (mode) {
            CalendarMode.HIJRI -> {
                val first = HijriCalendar.monthStart(HijriCalendar.FIRST_YEAR, 1, offset)
                val last = HijriCalendar.monthStart(HijriCalendar.LAST_YEAR, 12, offset)
                when {
                    date < first -> 0
                    date >= last -> HIJRI_PAGES - 1
                    else -> HijriCalendar.toHijri(date, offset).let {
                        (it.year - HijriCalendar.FIRST_YEAR) * 12 + it.month - 1
                    }
                }
            }
            CalendarMode.GREGORIAN ->
                ChronoUnit.MONTHS.between(firstGregorian, YearMonth.from(date)).toInt()
        }
        return page.coerceIn(0, pageCount(mode) - 1)
    }

    fun build(
        mode: CalendarMode,
        page: Int,
        offset: Int,
        today: LocalDate,
        firstDayOfWeek: DayOfWeek
    ): CalendarMonth {
        val p = page.coerceIn(0, pageCount(mode) - 1)
        val (start, length) = when (mode) {
            CalendarMode.HIJRI -> {
                val year = HijriCalendar.FIRST_YEAR + p / 12
                val month = p % 12 + 1
                HijriCalendar.monthStart(year, month, offset) to HijriCalendar.monthLength(year, month)
            }
            CalendarMode.GREGORIAN -> {
                val ym = firstGregorian.plusMonths(p.toLong())
                ym.atDay(1) to ym.lengthOfMonth()
            }
        }

        val days = (0 until length).map { i ->
            val date = start.plusDays(i.toLong())
            val hijri = HijriCalendar.toHijri(date, offset)
            CalendarDay(
                date = date,
                hijri = hijri,
                isToday = date == today,
                occasions = IslamicOccasions.on(hijri)
            )
        }

        val lead = (start.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
        val cells = List(CELLS) { i -> days.getOrNull(i - lead) }
        return CalendarMonth(mode = mode, cells = cells, days = days)
    }
}
