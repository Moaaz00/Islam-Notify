package com.islamnotify.alarm.presentation

import android.content.Context
import android.icu.text.DateFormatSymbols
import android.icu.util.Calendar
import android.icu.util.ULocale
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.WeekFields

/** Weekdays in the order and with clear short/full labels of the user's language/region. */
object AlarmDays {

    fun ordered(context: Context): List<DayOfWeek> {
        val first = WeekFields.of(locale(context)).firstDayOfWeek
        return (0L until 7L).map { first.plus(it) }
    }

    /**
     * Unambiguous short day name matching the Calendar weekday header (e.g. "Sun".."Sat" in EN,
     * "أحد".."سبت" in AR) — unlike TextStyle.NARROW, which collapses multiple days into the same
     * or near-identical letter.
     */
    fun short(context: Context, day: DayOfWeek): String {
        val uLocale = ULocale.forLocale(locale(context)).setKeywordValue("calendar", "gregorian")
        val symbols = DateFormatSymbols.getInstance(uLocale)
            .getWeekdays(DateFormatSymbols.STANDALONE, DateFormatSymbols.SHORT)
        val index = when (day) {
            DayOfWeek.SUNDAY -> Calendar.SUNDAY
            DayOfWeek.MONDAY -> Calendar.MONDAY
            DayOfWeek.TUESDAY -> Calendar.TUESDAY
            DayOfWeek.WEDNESDAY -> Calendar.WEDNESDAY
            DayOfWeek.THURSDAY -> Calendar.THURSDAY
            DayOfWeek.FRIDAY -> Calendar.FRIDAY
            DayOfWeek.SATURDAY -> Calendar.SATURDAY
        }
        return symbols.getOrNull(index)?.takeIf { it.isNotBlank() }
            ?: day.getDisplayName(TextStyle.SHORT_STANDALONE, locale(context))
    }

    fun full(context: Context, day: DayOfWeek): String =
        day.getDisplayName(TextStyle.FULL, locale(context))

    private fun locale(context: Context) = context.resources.configuration.locales[0]
}
