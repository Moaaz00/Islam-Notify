package com.islamnotify.athkar.domain

import com.islamnotify.athkar.domain.model.ReminderMode
import com.islamnotify.athkar.domain.model.ReminderSetting
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

object ReminderTimes {

    private const val DAYS_AHEAD = 2L

    /**
     * The first moment after [now] at which the reminder fires, or null when it is off.
     * After-prayer reminders use [anchorOn] (the anchor prayer's time on a date); on a date
     * without prayer times (no saved location yet) they fall back to the fixed time.
     */
    suspend fun next(
        now: ZonedDateTime,
        setting: ReminderSetting,
        anchorOn: suspend (LocalDate) -> ZonedDateTime?
    ): ZonedDateTime? {
        if (!setting.enabled) return null
        val minute = setting.fixedMinuteOfDay.coerceIn(0, 24 * 60 - 1)
        val fixedTime = LocalTime.of(minute / 60, minute % 60)
        for (day in 0..DAYS_AHEAD) {
            val date = now.toLocalDate().plusDays(day)
            val fixed = date.atTime(fixedTime).atZone(now.zone)
            val at = when (setting.mode) {
                ReminderMode.FIXED -> fixed
                ReminderMode.AFTER_PRAYER -> anchorOn(date)
                    ?.plusMinutes(setting.offsetMinutes.coerceIn(0, ReminderSetting.MAX_OFFSET).toLong())
                    ?: fixed
            }
            if (at.isAfter(now)) return at
        }
        return null
    }
}
