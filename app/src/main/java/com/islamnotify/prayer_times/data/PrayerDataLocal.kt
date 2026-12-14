package com.islamnotify.prayer_times.data

import com.islamnotify.prayer_times.domain.model.PrayerDay
import kotlinx.coroutines.CancellationException
import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import java.time.LocalDate
import java.time.ZoneId

class PrayerDataLocal(private val crashReporter: CrashReporter) {
    private val calculator = PrayerDayCalculator()

    fun fetchPrayerTimes(
        latitude: Double,
        longitude: Double,
        zoneId: ZoneId,
        method: CalculationMethod,
        prayerConfig: PrayerConfig,
        date: LocalDate = LocalDate.now(zoneId),
        cached: Map<LocalDate, PrayerDay> = emptyMap(),
        preferCache: Boolean = false
    ): PrayerTimes {
        val config = prayerConfig.copy(method = method)
        return resolveDays(date, cached, preferCache) { day ->
            calculator.calculate(day, latitude, longitude, config, zoneId)
        }
    }

    internal fun resolveDays(
        date: LocalDate,
        cached: Map<LocalDate, PrayerDay>,
        preferCache: Boolean,
        calculate: (LocalDate) -> PrayerDay
    ): PrayerTimes {
        fun resolve(day: LocalDate): PrayerDay? {
            val saved = cached[day]
            if (preferCache && saved != null) return saved
            return try {
                calculate(day)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (day == date && saved == null) throw e
                crashReporter.recordNonFatal(e)
                saved
            }
        }

        val selected = checkNotNull(resolve(date))
        val days = listOfNotNull(resolve(date.minusDays(1)), selected, resolve(date.plusDays(1)))
        return PrayerTimes(selected, days)
    }
}
