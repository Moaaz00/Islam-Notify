package com.islamnotify.athkar.data

import com.islamnotify.common.domain.PrayerScheduleListener
import javax.inject.Inject

/**
 * Athkar's part of the shared prayer-schedule hook: after a boot, a clock change or new prayer
 * inputs, the reminders' next times are computed again (after-prayer reminders move with Fajr/Asr).
 */
class AthkarScheduleListener @Inject constructor(
    private val scheduler: AthkarReminderScheduler
) : PrayerScheduleListener {
    override suspend fun onPrayerScheduleChanged(reason: PrayerScheduleListener.Reason) =
        scheduler.rescheduleAll()
}
