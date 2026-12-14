package com.islamnotify.alarm.domain

import com.islamnotify.prayer_times.domain.model.PrayerDay
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** Supplies the prayer times of a given date, or null when they can't be calculated. */
fun interface PrayerDaySource {
    fun dayOf(date: LocalDate): PrayerDay?
}

/** A regular ring: when, and (prayer alarms only) which prayer day it was calculated from. */
data class RingPlan(val ringAt: ZonedDateTime, val prayerDate: LocalDate?)

/**
 * Finds the next regular ring of an alarm. Pure: no Android, no clock, no storage.
 *
 * Looks at prayer days from yesterday to [LOOKAHEAD_DAYS] ahead (yesterday matters because
 * yesterday's "last third of the night" falls this morning), applies the alarm's rule, drops times
 * that are not strictly after [after], fall on a day that isn't picked, or are skipped, and returns
 * the earliest one left. Snoozes are handled by the caller.
 */
object NextRingCalculator {

    const val LOOKAHEAD_DAYS = 8L

    fun next(alarm: PrayerAlarm, after: ZonedDateTime, source: PrayerDaySource): RingPlan? {
        if (!alarm.enabled) return null
        val zone = after.zone
        val today = after.toLocalDate()

        var best: RingPlan? = null
        var date = today.minusDays(1)
        // A skipped weekly occurrence can put the next ring two weeks away.
        val skipping = (alarm.skipUntil ?: Long.MIN_VALUE) > after.toInstant().toEpochMilli() ||
            (alarm.skippedPrayerEpochDay ?: Long.MIN_VALUE) >= date.toEpochDay()
        val last = today.plusDays(LOOKAHEAD_DAYS + if (skipping) 7L else 0L)
        while (!date.isAfter(last)) {
            val candidate: RingPlan? = when (alarm.kind) {
                AlarmKind.PRAYER -> source.dayOf(date)?.get(alarm.prayer)?.let { prayerTime ->
                    RingPlan(
                        prayerTime.withZoneSameInstant(zone).plusMinutes(alarm.offsetMinutes.toLong()),
                        date
                    )
                }
                // ZonedDateTime.of moves a time inside a DST gap forward by the gap's length
                // (02:30 on a "spring forward" night becomes 03:30), which is what we want.
                AlarmKind.FIXED -> RingPlan(
                    ZonedDateTime.of(date, LocalTime.of(alarm.hour, alarm.minute), zone),
                    null
                )
            }
            if (candidate != null && isEligible(alarm, candidate.ringAt, after) &&
                !alreadyRang(alarm, candidate.prayerDate) &&
                (candidate.prayerDate == null || candidate.prayerDate.toEpochDay() != alarm.skippedPrayerEpochDay) &&
                (best == null || candidate.ringAt.isBefore(best.ringAt))
            ) {
                best = candidate
            }
            date = date.plusDays(1)
        }
        return best
    }

    private fun isEligible(alarm: PrayerAlarm, ringAt: ZonedDateTime, after: ZonedDateTime): Boolean {
        if (!ringAt.isAfter(after)) return false
        val skipUntil = alarm.skipUntil
        if (alarm.skippedPrayerEpochDay == null && skipUntil != null && ringAt.toInstant().toEpochMilli() <= skipUntil) return false
        if (alarm.repeatDays.isNotEmpty() && ringAt.dayOfWeek !in alarm.repeatDays) return false
        return true
    }

    /** A prayer day that already rang is never rung again (see [PrayerAlarm.lastRingPrayerEpochDay]). */
    private fun alreadyRang(alarm: PrayerAlarm, prayerDate: LocalDate?): Boolean =
        prayerDate != null && alarm.lastRingPrayerEpochDay == prayerDate.toEpochDay()
}
