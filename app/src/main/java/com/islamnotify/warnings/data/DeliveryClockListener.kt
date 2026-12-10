package com.islamnotify.warnings.data

import com.islamnotify.common.domain.PrayerScheduleListener
import javax.inject.Inject

/** The delivery log's part of the prayer-schedule hook: a clock or time-zone change. */
class DeliveryClockListener @Inject constructor(
    private val log: RoomDeliveryLog
) : PrayerScheduleListener {
    override suspend fun onPrayerScheduleChanged(reason: PrayerScheduleListener.Reason) {
        if (reason == PrayerScheduleListener.Reason.TIME_OR_ZONE_CHANGED) log.clockChanged()
    }
}
