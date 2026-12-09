package com.islamnotify.athkar.data

import android.util.Log
import com.islamnotify.athkar.domain.AthkarDay
import com.islamnotify.athkar.domain.AthkarSession
import com.islamnotify.athkar.domain.AthkarSessionSource
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.common.data.PrayerInputsReader
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.data.PrayerDayCalculator
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.LocalDate
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Prayer times for athkar, from saved inputs only (saved location + prayer settings): no GPS, no
 * network. Same source as alarms, so both agree with the Home screen.
 */
@Singleton
class AthkarPrayerTimes @Inject constructor(
    private val reader: PrayerInputsReader,
    private val calculator: PrayerDayCalculator,
    private val crashReporter: CrashReporter
) : AthkarSessionSource {

    /** The five prayers of [date] in the device zone, or null while no location is saved. */
    suspend fun timesFor(date: LocalDate, zone: java.time.ZoneId): Map<AthkarPrayer, ZonedDateTime>? {
        val inputs = reader.current(zone) ?: return null
        return try {
            val day = calculator.calculate(date, inputs.latitude, inputs.longitude, inputs.config, inputs.zone)
            buildMap {
                day[PrayerTypes.FAJR]?.let { put(AthkarPrayer.FAJR, it) }
                day[PrayerTypes.ZUHR]?.let { put(AthkarPrayer.ZUHR, it) }
                day[PrayerTypes.ASR]?.let { put(AthkarPrayer.ASR, it) }
                day[PrayerTypes.SUNSET]?.let { put(AthkarPrayer.MAGHRIB, it) }
                day[PrayerTypes.ISHA]?.let { put(AthkarPrayer.ISHA, it) }
            }.takeIf { it.size == AthkarPrayer.entries.size }
        } catch (e: Exception) {
            Log.e(TAG, "prayer day calculation failed for $date", e)
            crashReporter.recordNonFatal(e)
            null
        }
    }

    override suspend fun current(now: ZonedDateTime): AthkarSession {
        val todayFajr = timesFor(now.toLocalDate(), now.zone)?.get(AthkarPrayer.FAJR)
        val date = AthkarDay.dateOf(now, todayFajr)
        val times = timesFor(date, now.zone)
        return AthkarSession(date, times, AthkarDay.currentPrayer(now, times))
    }

    private companion object {
        const val TAG = "Athkar"
    }
}
