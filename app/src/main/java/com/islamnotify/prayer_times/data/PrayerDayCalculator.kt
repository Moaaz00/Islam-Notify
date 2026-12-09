package com.islamnotify.prayer_times.data

import com.batoulapps.adhan2.CalculationMethod
import com.batoulapps.adhan2.Coordinates
import com.batoulapps.adhan2.SunnahTimes
import com.batoulapps.adhan2.data.DateComponents
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerDay
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.prayer_times.domain.model.dstShiftMinutes
import kotlinx.datetime.Instant
import kotlinx.datetime.toJavaInstant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/**
 * Calculates [PrayerDay]s for any date.
 *
 * Mirrors [PrayerDataLocal.fetchPrayerTimes] rule for rule (same library, method, minute
 * adjustments, iqama/duha derivation, cut to the whole minute), but returns real date-times
 * instead of "HH:mm" text, so callers can work with any day and with times after midnight.
 * PrayerDayCalculatorTest checks that both produce the same minutes.
 */
class PrayerDayCalculator @Inject constructor() {

    fun calculate(
        date: LocalDate,
        latitude: Double,
        longitude: Double,
        config: PrayerConfig,
        zoneId: ZoneId
    ): PrayerDay {
        val method = config.method ?: CalculationMethod.MUSLIM_WORLD_LEAGUE
        val adhan = com.batoulapps.adhan2.PrayerTimes(
            Coordinates(latitude = latitude, longitude = longitude),
            DateComponents(year = date.year, month = date.monthValue, day = date.dayOfMonth),
            method.parameters
        )
        val sunnah = SunnahTimes(adhan)

        // Daylight saving moves the calculated times; iqama and duha follow their prayer.
        val dst = config.dstShiftMinutes
        fun Instant.local(offsetMinutes: Int): ZonedDateTime =
            toJavaInstant().atZone(zoneId).truncatedTo(ChronoUnit.MINUTES)
                .plusMinutes((offsetMinutes + dst).toLong())

        val fajr = adhan.fajr.local(config.fajrOffset)
        val sunrise = adhan.sunrise.local(config.sunriseOffset)
        val zuhr = adhan.dhuhr.local(config.zuhrOffset)
        val asr = adhan.asr.local(config.asrOffset)
        val sunset = adhan.maghrib.local(config.sunsetOffset)
        val isha = adhan.isha.local(config.ishaOffset)

        return PrayerDay(
            date = date,
            times = mapOf(
                PrayerTypes.FAJR to fajr,
                PrayerTypes.IQAMA_FAJR to fajr.plusMinutes(config.iqamaFajrOffset.toLong()),
                PrayerTypes.SUNRISE to sunrise,
                PrayerTypes.DUHA to sunrise.plusMinutes(config.duhaSunriseOffset.toLong()),
                PrayerTypes.ZUHR to zuhr,
                PrayerTypes.IQAMA_ZUHR to zuhr.plusMinutes(config.iqamaZuhrOffset.toLong()),
                PrayerTypes.ASR to asr,
                PrayerTypes.IQAMA_ASR to asr.plusMinutes(config.iqamaAsrOffset.toLong()),
                PrayerTypes.SUNSET to sunset,
                PrayerTypes.IQAMA_SUNSET to sunset.plusMinutes(config.iqamaSunsetOffset.toLong()),
                PrayerTypes.ISHA to isha,
                PrayerTypes.IQAMA_ISHA to isha.plusMinutes(config.iqamaIshaOffset.toLong()),
                PrayerTypes.MIDNIGHT to sunnah.middleOfTheNight.local(config.midnightOffset),
                PrayerTypes.LAST_THIRD to sunnah.lastThirdOfTheNight.local(config.lastThirdOffset)
            )
        )
    }
}
