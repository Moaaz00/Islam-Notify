package com.islamnotify.location.data

import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.prayer_times.data.PrayerDayCalculator
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class CityPreviewTest {

    private val calculator = PrayerDayCalculator()
    private val cairoZone = ZoneId.of("Africa/Cairo")
    private val now = ZonedDateTime.of(2026, 3, 10, 14, 30, 0, 0, cairoZone)

    @Test
    fun `shows the five prayers in order`() {
        val preview = CityPreview.of(calculator, 31.2001, 29.9187, PrayerConfig(method = CalculationMethod.EGYPTIAN), now)
        assertEquals(
            listOf(PrayerTypes.FAJR, PrayerTypes.ZUHR, PrayerTypes.ASR, PrayerTypes.SUNSET, PrayerTypes.ISHA),
            preview.times.map { it.first }
        )
        val times = preview.times.map { it.second }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun `uses the Home screen calculation for today in the phone's zone`() {
        val config = PrayerConfig(method = CalculationMethod.EGYPTIAN, fajrOffset = 2, ishaOffset = -3)
        val preview = CityPreview.of(calculator, 31.2001, 29.9187, config, now)
        val expected = calculator.calculate(LocalDate.of(2026, 3, 10), 31.2001, 29.9187, config, cairoZone)
        preview.times.forEach { (prayer, time) -> assertEquals(prayer.name, expected[prayer], time) }
        assertTrue(preview.times.all { it.second.zone == cairoZone && it.second.toLocalDate() == now.toLocalDate() })
    }

    @Test
    fun `reports the method the times use`() {
        val preview = CityPreview.of(calculator, 21.4225, 39.8262, PrayerConfig(method = CalculationMethod.UMM_AL_QURA), now)
        assertEquals(CalculationMethod.UMM_AL_QURA, preview.method)
    }
}
