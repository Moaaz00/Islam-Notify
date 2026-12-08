package com.islamnotify.athkar

import com.islamnotify.athkar.domain.ReminderTimes
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.domain.model.ReminderMode
import com.islamnotify.athkar.domain.model.ReminderSetting
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderTimesTest {

    private val zone = ZoneId.of("Africa/Cairo")
    private fun at(day: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone)
    private val fajr: suspend (LocalDate) -> ZonedDateTime? = { d -> d.atTime(5, 10).atZone(zone) }
    private val morning = ReminderSetting.default(ReminderKind.MORNING).copy(enabled = true)

    @Test
    fun offReminderNeverFires() = runBlocking {
        assertNull(ReminderTimes.next(at(8, 4, 0), morning.copy(enabled = false), fajr))
    }

    @Test
    fun afterPrayerTodayWhenStillAhead() = runBlocking {
        assertEquals(at(8, 5, 30), ReminderTimes.next(at(8, 4, 0), morning, fajr))
    }

    @Test
    fun afterPrayerTomorrowOncePassed() = runBlocking {
        assertEquals(at(9, 5, 30), ReminderTimes.next(at(8, 5, 30), morning, fajr))
    }

    @Test
    fun fixedTime() = runBlocking {
        val fixed = morning.copy(mode = ReminderMode.FIXED, fixedMinuteOfDay = 7 * 60 + 15)
        assertEquals(at(8, 7, 15), ReminderTimes.next(at(8, 6, 0), fixed, fajr))
        assertEquals(at(9, 7, 15), ReminderTimes.next(at(8, 8, 0), fixed, fajr))
    }

    @Test
    fun withoutPrayerTimesFallsBackToFixed() = runBlocking {
        assertEquals(at(8, 6, 0), ReminderTimes.next(at(8, 4, 0), morning) { null })
    }
}
