package com.islamnotify.alarm.data

import android.os.SystemClock
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.common.domain.PrayerScheduleListener
import javax.inject.Inject

/**
 * Alarms' part of the shared prayer-schedule hook: whatever moved (boot, clock, location, method,
 * minute adjustments), recompute every alarm. Missed rings are noticed by the scheduler itself.
 * On APP_START this repairs alarms left unregistered (force stop, process killed mid-ring, a ring
 * that couldn't start); it is idempotent and leaves ringing and snoozed alarms as they are.
 */
class AlarmScheduleListener @Inject constructor(
    private val scheduler: AlarmScheduler
) : PrayerScheduleListener {
    override suspend fun onPrayerScheduleChanged(reason: PrayerScheduleListener.Reason) {
        // BOOT_OR_UPDATE also covers an app update, when a ring may really be in flight (alarms
        // survive updates). Only a recent boot means nothing can be in flight.
        val afterBoot = reason == PrayerScheduleListener.Reason.BOOT_OR_UPDATE &&
            SystemClock.elapsedRealtime() < RECENT_BOOT_MS
        check(scheduler.rescheduleAll(afterBoot)) { "Alarm registrations incomplete" }
    }

    private companion object {
        const val RECENT_BOOT_MS = 10 * 60_000L
    }
}
