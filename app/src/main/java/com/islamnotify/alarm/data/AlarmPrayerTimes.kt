package com.islamnotify.alarm.data

import android.util.Log
import com.islamnotify.alarm.domain.PrayerDaySource
import com.islamnotify.common.data.PrayerInputs
import com.islamnotify.common.data.PrayerInputsReader
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.data.PrayerDayCalculator
import com.islamnotify.prayer_times.domain.model.PrayerDay
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Prayer times for alarms, from saved inputs only (see [PrayerInputsReader]): no GPS, no network.
 */
@Singleton
class AlarmPrayerTimes @Inject constructor(
    private val reader: PrayerInputsReader,
    private val calculator: PrayerDayCalculator,
    private val crashReporter: CrashReporter
) {

    /** A memoizing [PrayerDaySource] for [inputs]. */
    fun source(inputs: PrayerInputs): PrayerDaySource {
        val cache = HashMap<LocalDate, PrayerDay?>()
        return PrayerDaySource { date ->
            cache.getOrPut(date) {
                try {
                    calculator.calculate(date, inputs.latitude, inputs.longitude, inputs.config, inputs.zone)
                } catch (e: Exception) {
                    Log.e(TAG, "prayer day calculation failed for $date", e)
                    crashReporter.recordNonFatal(e)
                    null
                }
            }
        }
    }

    /** Source for the current saved inputs, or null while no location has been saved. */
    suspend fun currentSource(zone: ZoneId = ZoneId.systemDefault()): PrayerDaySource? =
        reader.current(zone)?.let(::source)

    private companion object {
        const val TAG = "AlarmFlow"
    }
}
