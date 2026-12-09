package com.islamnotify.prayer_times.data

import com.batoulapps.adhan2.CalculationMethod
import com.batoulapps.adhan2.Coordinates
import com.batoulapps.adhan2.SunnahTimes
import com.batoulapps.adhan2.data.DateComponents
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import com.islamnotify.prayer_times.domain.model.dstShiftMinutes
import com.islamnotify.prayer_times.util.PrayerUtils.addMinutesToTime
import kotlinx.datetime.Instant
import kotlinx.datetime.toJavaInstant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class PrayerDataLocal(private val crashReporter: CrashReporter) {
    fun fetchPrayerTimes(
        latitude: Double,
        longitude: Double,
        zoneId: ZoneId,
        method: CalculationMethod,
        prayerConfig: PrayerConfig,
        date: LocalDate = LocalDate.now()
    ): PrayerTimes {

        val coordinates = Coordinates(latitude = latitude, longitude = longitude)
        val dateComponents = DateComponents(
            year = date.year,
            month = date.monthValue,
            day = date.dayOfMonth
        )

        val fetchedPrayerTimes =
            com.batoulapps.adhan2.PrayerTimes(coordinates, dateComponents, method.parameters)
        val sunnahTimes = SunnahTimes(fetchedPrayerTimes)
        val prayerTimes = PrayerTimes()

        // Daylight saving moves the calculated times; iqama and duha follow their prayer.
        val dst = prayerConfig.dstShiftMinutes
        prayerTimes.fajr = fetchedPrayerTimes.fajr.formatPrayer(zoneId).addMinutesToTime(prayerConfig.fajrOffset + dst)
        prayerTimes.iqamaFajr = prayerTimes.fajr.addMinutesToTime(prayerConfig.iqamaFajrOffset)
        prayerTimes.sunrise = fetchedPrayerTimes.sunrise.formatPrayer(zoneId).addMinutesToTime(prayerConfig.sunriseOffset + dst)
        prayerTimes.duha = prayerTimes.sunrise.addMinutesToTime(prayerConfig.duhaSunriseOffset)
        prayerTimes.zuhr = fetchedPrayerTimes.dhuhr.formatPrayer(zoneId).addMinutesToTime(prayerConfig.zuhrOffset + dst)
        prayerTimes.iqamaZuhr = prayerTimes.zuhr.addMinutesToTime(prayerConfig.iqamaZuhrOffset)
        prayerTimes.asr = fetchedPrayerTimes.asr.formatPrayer(zoneId).addMinutesToTime(prayerConfig.asrOffset + dst)
        prayerTimes.iqamaAsr = prayerTimes.asr.addMinutesToTime(prayerConfig.iqamaAsrOffset)
        prayerTimes.sunset = fetchedPrayerTimes.maghrib.formatPrayer(zoneId).addMinutesToTime(prayerConfig.sunsetOffset + dst)
        prayerTimes.iqamaSunset = prayerTimes.sunset.addMinutesToTime(prayerConfig.iqamaSunsetOffset)
        prayerTimes.isha = fetchedPrayerTimes.isha.formatPrayer(zoneId).addMinutesToTime(prayerConfig.ishaOffset + dst)
        prayerTimes.iqamaIsha = prayerTimes.isha.addMinutesToTime(prayerConfig.iqamaIshaOffset)
        prayerTimes.lastThird = sunnahTimes.lastThirdOfTheNight.formatPrayer(zoneId).addMinutesToTime(prayerConfig.lastThirdOffset + dst)
        prayerTimes.midnight = sunnahTimes.middleOfTheNight.formatPrayer(zoneId).addMinutesToTime(prayerConfig.midnightOffset + dst)

        return prayerTimes
    }

    fun Instant.formatPrayer(zoneId: ZoneId): String {
        try {
            val formatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
            val zonedDateTime = this.toJavaInstant().atZone(zoneId)
            return formatter.format(zonedDateTime)

        } catch (e: Exception) {
            // Formatting a calculated prayer instant failed — was silent; the empty string it returns
            // corrupts downstream prayer times, so this is a real defect worth reporting.
            crashReporter.recordNonFatal(e)
            return String()
        }
    }

}