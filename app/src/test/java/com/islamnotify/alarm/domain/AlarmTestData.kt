package com.islamnotify.alarm.domain

import com.islamnotify.prayer_times.domain.model.PrayerDay
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A predictable prayer timetable for tests (Cairo zone, no DST in January):
 * Fajr moves one minute per day of month so "the alarm follows the prayer" is visible.
 */
internal object AlarmTestData {
    val zone: ZoneId = ZoneId.of("Africa/Cairo")
    /** A Tuesday. */
    val tuesday: LocalDate = LocalDate.of(2026, 1, 13)

    fun fajrOf(date: LocalDate): ZonedDateTime =
        at(date, LocalTime.of(4, 30).plusMinutes((date.dayOfMonth % 5).toLong()))

    fun day(date: LocalDate): PrayerDay = PrayerDay(
        date,
        mapOf(
            PrayerTypes.FAJR to fajrOf(date),
            PrayerTypes.IQAMA_FAJR to fajrOf(date).plusMinutes(25),
            PrayerTypes.SUNRISE to at(date, "06:00"),
            PrayerTypes.DUHA to at(date, "06:20"),
            PrayerTypes.ZUHR to at(date, "12:00"),
            PrayerTypes.IQAMA_ZUHR to at(date, "12:20"),
            PrayerTypes.ASR to at(date, "15:30"),
            PrayerTypes.IQAMA_ASR to at(date, "15:50"),
            PrayerTypes.SUNSET to at(date, "18:00"),
            PrayerTypes.IQAMA_SUNSET to at(date, "18:15"),
            PrayerTypes.ISHA to at(date, "19:30"),
            PrayerTypes.IQAMA_ISHA to at(date, "19:50"),
            PrayerTypes.MIDNIGHT to at(date, "23:15"),
            PrayerTypes.LAST_THIRD to at(date.plusDays(1), "01:30")
        )
    )

    val source = PrayerDaySource { day(it) }

    fun at(date: LocalDate, time: String): ZonedDateTime = at(date, LocalTime.parse(time))
    fun at(date: LocalDate, time: LocalTime): ZonedDateTime = LocalDateTime.of(date, time).atZone(zone)

    fun prayerAlarm(prayer: PrayerTypes, offset: Int, vararg days: java.time.DayOfWeek) =
        PrayerAlarm(id = 1, kind = AlarmKind.PRAYER, prayer = prayer, offsetMinutes = offset, repeatDays = days.toSet())

    fun fixedAlarm(hour: Int, minute: Int, vararg days: java.time.DayOfWeek) =
        PrayerAlarm(id = 2, kind = AlarmKind.FIXED, hour = hour, minute = minute, repeatDays = days.toSet())
}
