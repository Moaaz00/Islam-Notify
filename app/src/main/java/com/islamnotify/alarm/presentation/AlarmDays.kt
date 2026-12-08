package com.islamnotify.alarm.presentation

import android.content.Context
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.time.temporal.WeekFields

/** Weekdays in the order and with the initials of the user's language/region. */
object AlarmDays {

    fun ordered(context: Context): List<DayOfWeek> {
        val first = WeekFields.of(locale(context)).firstDayOfWeek
        return (0L until 7L).map { first.plus(it) }
    }

    fun initial(context: Context, day: DayOfWeek): String =
        day.getDisplayName(TextStyle.NARROW, locale(context))

    fun full(context: Context, day: DayOfWeek): String =
        day.getDisplayName(TextStyle.FULL, locale(context))

    private fun locale(context: Context) = context.resources.configuration.locales[0]
}
