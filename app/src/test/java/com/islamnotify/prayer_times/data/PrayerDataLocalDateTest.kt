package com.islamnotify.prayer_times.data

import com.batoulapps.adhan2.CalculationMethod
import com.batoulapps.adhan2.Coordinates
import com.batoulapps.adhan2.data.DateComponents
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import kotlinx.datetime.toJavaInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class PrayerDataLocalDateTest {

    private val reporter = object : CrashReporter {
        override fun recordNonFatal(t: Throwable, vararg keys: Pair<String, Any?>) = throw AssertionError(t)
        override fun log(message: String) = Unit
        override fun setKey(key: String, value: Any?) = Unit
    }
    private val local = PrayerDataLocal(reporter)
    private val cairo = ZoneId.of("Africa/Cairo")
    private val lat = 30.0444
    private val lng = 31.2357
    private val method = CalculationMethod.EGYPTIAN
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

    private fun fetch(date: LocalDate, config: PrayerConfig = PrayerConfig(method = method)) =
        local.fetchPrayerTimes(lat, lng, cairo, method, config, date)

    /** What adhan itself gives for [date], formatted at a fixed UTC [offset]: the expected value. */
    private fun adhanFajrAndMaghrib(date: LocalDate, offset: ZoneOffset): Pair<String, String> {
        val t = com.batoulapps.adhan2.PrayerTimes(
            Coordinates(lat, lng),
            DateComponents(date.year, date.monthValue, date.dayOfMonth),
            method.parameters
        )
        return hhmm.format(t.fajr.toJavaInstant().atOffset(offset)) to
            hhmm.format(t.maghrib.toJavaInstant().atOffset(offset))
    }

    @Test
    fun `calculates the given date, not today`() {
        val winter = LocalDate.of(2026, 1, 13)
        val result = fetch(winter)
        val (fajr, maghrib) = adhanFajrAndMaghrib(winter, ZoneOffset.ofHours(2)) // EET
        assertEquals(fajr, result.fajr)
        assertEquals(maghrib, result.sunset)
    }

    @Test
    fun `different dates give different times`() {
        assertNotEquals(fetch(LocalDate.of(2026, 1, 13)).fajr, fetch(LocalDate.of(2026, 7, 13)).fajr)
    }

    @Test
    fun `summer date is formatted with that date's own UTC offset`() {
        // Egypt observes DST in summer (UTC+3, since 2023); a summer date must not use winter's +2.
        val summer = LocalDate.of(2026, 7, 13)
        val (fajr, maghrib) = adhanFajrAndMaghrib(summer, ZoneOffset.ofHours(3)) // EEST
        val result = fetch(summer)
        assertEquals(fajr, result.fajr)
        assertEquals(maghrib, result.sunset)
    }

    @Test
    fun `user minute offsets are applied for any date`() {
        val day = LocalDate.of(2026, 3, 1)
        val base = fetch(day)
        val shifted = fetch(day, PrayerConfig(method = method, fajrOffset = 5, iqamaFajrOffset = 25))
        val plus5 = LocalTime.parse(base.fajr, hhmm).plusMinutes(5).format(hhmm)
        assertEquals(plus5, shifted.fajr)
        assertEquals(LocalTime.parse(plus5, hhmm).plusMinutes(25).format(hhmm), shifted.iqamaFajr)
    }

    @Test
    fun `default date parameter is today`() {
        assertEquals(
            local.fetchPrayerTimes(lat, lng, cairo, method, PrayerConfig(method = method)),
            fetch(LocalDate.now())
        )
    }
}
