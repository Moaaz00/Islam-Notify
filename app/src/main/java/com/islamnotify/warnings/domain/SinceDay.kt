package com.islamnotify.warnings.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How "Location hasn't updated since {day}" names the day: yesterday, a weekday, or a date. */
sealed interface SinceDay {
    data object Yesterday : SinceDay
    data class Weekday(val day: DayOfWeek) : SinceDay
    data class Date(val date: LocalDate) : SinceDay

    companion object {
        /** By calendar days in [zone]: 1 = yesterday, 2–6 = the weekday, 7 or more = the date. */
        fun of(since: Long, now: Long, zone: ZoneId): SinceDay {
            val sinceDate = Instant.ofEpochMilli(since).atZone(zone).toLocalDate()
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val days = ChronoUnit.DAYS.between(sinceDate, today)
            return when {
                // A clock set back can make it look like today: still at least a day old.
                days <= 1 -> Yesterday
                days < 7 -> Weekday(sinceDate.dayOfWeek)
                else -> Date(sinceDate)
            }
        }
    }
}
