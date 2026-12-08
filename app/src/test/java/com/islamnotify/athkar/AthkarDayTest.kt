package com.islamnotify.athkar

import com.islamnotify.athkar.domain.AthkarDay
import com.islamnotify.athkar.domain.model.AthkarPrayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AthkarDayTest {

    private val zone = ZoneId.of("Africa/Cairo")
    private fun at(day: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, zone)

    private val times8 = mapOf(
        AthkarPrayer.FAJR to at(8, 5, 0),
        AthkarPrayer.ZUHR to at(8, 11, 50),
        AthkarPrayer.ASR to at(8, 14, 40),
        AthkarPrayer.MAGHRIB to at(8, 17, 0),
        AthkarPrayer.ISHA to at(8, 18, 25)
    )

    @Test
    fun dayStartsAtFajr() {
        assertEquals(LocalDate.of(2026, 12, 7), AthkarDay.dateOf(at(8, 0, 30), at(8, 5, 0)))
        assertEquals(LocalDate.of(2026, 12, 7), AthkarDay.dateOf(at(8, 4, 59), at(8, 5, 0)))
        assertEquals(LocalDate.of(2026, 12, 8), AthkarDay.dateOf(at(8, 5, 0), at(8, 5, 0)))
        assertEquals(LocalDate.of(2026, 12, 8), AthkarDay.dateOf(at(8, 23, 59), at(8, 5, 0)))
    }

    @Test
    fun withoutPrayerTimesTheDayStartsAtThree() {
        assertEquals(LocalDate.of(2026, 12, 7), AthkarDay.dateOf(at(8, 2, 59), null))
        assertEquals(LocalDate.of(2026, 12, 8), AthkarDay.dateOf(at(8, 3, 0), null))
    }

    @Test
    fun currentPrayerIsTheLatestStarted() {
        assertEquals(AthkarPrayer.FAJR, AthkarDay.currentPrayer(at(8, 6, 0), times8))
        assertEquals(AthkarPrayer.ZUHR, AthkarDay.currentPrayer(at(8, 11, 50), times8))
        assertEquals(AthkarPrayer.MAGHRIB, AthkarDay.currentPrayer(at(8, 18, 0), times8))
        // After midnight the athkar day is still the 8th: Isha.
        assertEquals(AthkarPrayer.ISHA, AthkarDay.currentPrayer(at(9, 1, 0), times8))
        assertNull(AthkarDay.currentPrayer(at(8, 6, 0), null))
    }

    @Test
    fun sessionKeys() {
        val date = LocalDate.of(2026, 12, 8)
        assertEquals("2026-12-08", AthkarDay.sessionKey(date, null))
        assertEquals("2026-12-08#maghrib", AthkarDay.sessionKey(date, AthkarPrayer.MAGHRIB))
        assertEquals(date, AthkarDay.dateOfSessionKey("2026-12-08#maghrib"))
        assertNull(AthkarDay.dateOfSessionKey("garbage"))
    }
}
