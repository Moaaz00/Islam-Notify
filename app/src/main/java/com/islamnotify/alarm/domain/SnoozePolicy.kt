package com.islamnotify.alarm.domain

import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Snooze rules:
 * - length moves in [AlarmDefaults.SNOOZE_STEP_MINUTES] steps between min and max;
 * - at most [PrayerAlarm.maxSnoozes] snoozes per ring;
 * - prayer alarms can't snooze past the end of the prayer's time (the "deadline").
 */
object SnoozePolicy {

    /**
     * End of the prayer's time for the ring scheduled at [ringAt], or null when there is no limit:
     * fixed-time alarms, alarms after sunrise, or a rule whose ring already lands after the end
     * (e.g. 3 h after Maghrib). Decided from the scheduled ring, not from "now", so the limit
     * stays in force once the end has passed.
     */
    fun deadline(
        alarm: PrayerAlarm,
        prayerDate: LocalDate?,
        ringAt: ZonedDateTime,
        source: PrayerDaySource
    ): ZonedDateTime? {
        if (alarm.kind != AlarmKind.PRAYER || prayerDate == null) return null
        val end = PrayerWindow.endOf(alarm.prayer, prayerDate, source) ?: return null
        return end.takeIf { ringAt.isBefore(it) }
    }

    /** Longest snooze allowed now, in minutes; 0 means snoozing isn't possible. */
    fun maxMinutes(alarm: PrayerAlarm, now: ZonedDateTime, deadline: ZonedDateTime?): Int {
        if (alarm.snoozeCount >= alarm.maxSnoozes) return 0
        val cap = AlarmDefaults.SNOOZE_MAX_MINUTES
        if (deadline == null) return cap
        if (!now.isBefore(deadline)) return 0
        val minutesLeft = Duration.between(now, deadline).toMinutes()
        val step = AlarmDefaults.SNOOZE_STEP_MINUTES
        val fitting = (minutesLeft / step * step).toInt()
        return if (fitting < AlarmDefaults.SNOOZE_MIN_MINUTES) 0 else minOf(cap, fitting)
    }

    /** Puts [requested] on the step grid and inside [min, [max]]. Returns 0 when [max] is 0. */
    fun clamp(requested: Int, max: Int): Int {
        if (max < AlarmDefaults.SNOOZE_MIN_MINUTES) return 0
        val step = AlarmDefaults.SNOOZE_STEP_MINUTES
        val onGrid = (requested / step) * step
        return onGrid.coerceIn(AlarmDefaults.SNOOZE_MIN_MINUTES, max)
    }
}
