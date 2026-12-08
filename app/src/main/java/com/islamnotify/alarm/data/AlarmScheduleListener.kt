package com.islamnotify.alarm.data

import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.common.domain.PrayerScheduleListener
import javax.inject.Inject

/**
 * Alarms' part of the shared prayer-schedule hook: whatever moved (boot, clock, location, method,
 * minute adjustments), recompute every alarm. Missed rings are noticed by the scheduler itself.
 */
class AlarmScheduleListener @Inject constructor(
    private val scheduler: AlarmScheduler
) : PrayerScheduleListener {
    override suspend fun onPrayerScheduleChanged(reason: PrayerScheduleListener.Reason) {
        scheduler.rescheduleAll(afterBoot = reason == PrayerScheduleListener.Reason.BOOT_OR_UPDATE)
    }
}
