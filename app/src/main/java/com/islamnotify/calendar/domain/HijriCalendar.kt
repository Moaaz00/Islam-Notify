package com.islamnotify.calendar.domain

import com.islamnotify.calendar.domain.model.HijriDate
import java.time.LocalDate
import java.time.chrono.HijrahChronology
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit

/**
 * Hijri <-> Gregorian conversion with the user's Hijri adjustment.
 *
 * The app defines the shown Hijri date as `UmmAlQura(gregorian) + offset days` (see
 * `CalendarRepositoryImpl.getHijriDate`). Everything here follows that one definition, so the
 * calendar, the main screen and the event notifications always agree.
 *
 * `HijrahChronology` only knows 1300..1600 AH. [FIRST_YEAR]..[LAST_YEAR] stays one year inside
 * that, so a +/-2 day adjustment can never step outside the table.
 */
object HijriCalendar {

    const val FIRST_YEAR = 1301
    const val LAST_YEAR = 1599

    fun toHijri(date: LocalDate, offset: Int): HijriDate {
        val h = HijrahChronology.INSTANCE.date(date).plus(offset.toLong(), ChronoUnit.DAYS)
        return HijriDate(
            year = h.get(ChronoField.YEAR),
            month = h.get(ChronoField.MONTH_OF_YEAR),
            day = h.get(ChronoField.DAY_OF_MONTH)
        )
    }

    /** The Gregorian date on which the shown Hijri month [year]/[month] starts. */
    fun monthStart(year: Int, month: Int, offset: Int): LocalDate =
        LocalDate.from(HijrahDate.of(year, month, 1)).minusDays(offset.toLong())

    /** 29 or 30. The adjustment shifts a month, it never changes its length. */
    fun monthLength(year: Int, month: Int): Int = HijrahDate.of(year, month, 1).lengthOfMonth()
}
