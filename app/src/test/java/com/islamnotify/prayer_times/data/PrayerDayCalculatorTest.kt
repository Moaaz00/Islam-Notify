package com.islamnotify.prayer_times.data

import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Guards that [PrayerDayCalculator] (real date-times, any day) gives exactly the minutes that the
 * existing [PrayerDataLocal.fetchPrayerTimes] (Home screen, "HH:mm" text) gives — same library,
 * method, minute adjustments, iqama/duha rules and minute cut.
 */
class PrayerDayCalculatorTest {

    private val noOpReporter = object : CrashReporter {
        override fun recordNonFatal(t: Throwable, vararg keys: Pair<String, Any?>) = throw t
        override fun log(message: String) = Unit
        override fun setKey(key: String, value: Any?) = Unit
    }

    private val existing = PrayerDataLocal(noOpReporter)
    private val calculator = PrayerDayCalculator()
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    private data class Place(val name: String, val lat: Double, val lng: Double, val method: CalculationMethod)

    private val places = listOf(
        Place("Cairo", 30.0444, 31.2357, CalculationMethod.EGYPTIAN),
        Place("Madinah", 24.4672, 39.6111, CalculationMethod.UMM_AL_QURA),
        Place("London", 51.5074, -0.1278, CalculationMethod.MOON_SIGHTING_COMMITTEE),
        Place("New York", 40.7128, -74.0060, CalculationMethod.NORTH_AMERICA),
        Place("Jakarta", -6.2088, 106.8456, CalculationMethod.MUSLIM_WORLD_LEAGUE),
        Place("Karachi", 24.8607, 67.0011, CalculationMethod.KARACHI)
    )

    private val adjusted = PrayerConfig(
        fajrOffset = 2, iqamaFajrOffset = 30, sunriseOffset = -1, duhaSunriseOffset = 15,
        zuhrOffset = 3, iqamaZuhrOffset = 10, asrOffset = 1, iqamaAsrOffset = 25,
        sunsetOffset = 2, iqamaSunsetOffset = 5, ishaOffset = -3, iqamaIshaOffset = 15,
        midnightOffset = 5, lastThirdOffset = -4
    )

    private fun PrayerTimes.textOf(type: PrayerTypes): String = when (type) {
        PrayerTypes.FAJR -> fajr
        PrayerTypes.IQAMA_FAJR -> iqamaFajr
        PrayerTypes.SUNRISE -> sunrise
        PrayerTypes.DUHA -> duha
        PrayerTypes.ZUHR -> zuhr
        PrayerTypes.IQAMA_ZUHR -> iqamaZuhr
        PrayerTypes.ASR -> asr
        PrayerTypes.IQAMA_ASR -> iqamaAsr
        PrayerTypes.SUNSET -> sunset
        PrayerTypes.IQAMA_SUNSET -> iqamaSunset
        PrayerTypes.ISHA -> isha
        PrayerTypes.IQAMA_ISHA -> iqamaIsha
        PrayerTypes.MIDNIGHT -> midnight
        PrayerTypes.LAST_THIRD -> lastThird
        PrayerTypes.EMPTY -> error("not a time")
    }

    private fun assertSameMinutes(config: PrayerConfig) {
        // fetchPrayerTimes always calculates for "today", so compare on today.
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        for (place in places) {
            config.method = place.method
            val old = existing.fetchPrayerTimes(
                latitude = place.lat,
                longitude = place.lng,
                zoneId = zone,
                method = place.method,
                prayerConfig = config
            )
            val new = calculator.calculate(today, place.lat, place.lng, config, zone)
            for (type in PrayerTypes.entries - PrayerTypes.EMPTY) {
                val newTime = new[type] ?: throw AssertionError("${place.name}: no $type")
                assertEquals("${place.name} $type", old.textOf(type), hhmm.format(newTime))
            }
        }
    }

    @Test
    fun `matches the Home screen calculation with default settings`() = assertSameMinutes(PrayerConfig())

    @Test
    fun `matches the Home screen calculation with minute adjustments`() = assertSameMinutes(adjusted)

    @Test
    fun `matches the Home screen calculation with daylight saving on`() =
        assertSameMinutes(adjusted.copy(isDaylightSavingEnabled = true))

    @Test
    fun `daylight saving moves every time exactly one hour later`() {
        val zone = ZoneId.of("Africa/Cairo")
        val date = LocalDate.of(2026, 7, 1)
        val config = adjusted.copy(method = CalculationMethod.EGYPTIAN)
        val off = calculator.calculate(date, 30.0444, 31.2357, config, zone)
        val on = calculator.calculate(date, 30.0444, 31.2357, config.copy(isDaylightSavingEnabled = true), zone)
        for (type in PrayerTypes.entries - PrayerTypes.EMPTY) {
            assertEquals("$type", off[type]!!.plusHours(1), on[type])
        }
    }

    @Test
    fun `night times keep their real date after midnight`() {
        val zone = ZoneId.of("Africa/Cairo")
        val date = LocalDate.of(2026, 1, 13)
        val day = calculator.calculate(date, 30.0444, 31.2357, PrayerConfig(method = CalculationMethod.EGYPTIAN), zone)

        val lastThird = day[PrayerTypes.LAST_THIRD]!!
        assertEquals("last third belongs to the following night", date.plusDays(1), lastThird.toLocalDate())
        assertTrue("last third is after that day's isha", lastThird.isAfter(day[PrayerTypes.ISHA]))
        assertTrue("fajr is the same date", day[PrayerTypes.FAJR]!!.toLocalDate() == date)
        assertEquals(0, day[PrayerTypes.FAJR]!!.second)
    }
}
