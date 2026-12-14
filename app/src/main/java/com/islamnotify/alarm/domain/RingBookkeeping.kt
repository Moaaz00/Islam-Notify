package com.islamnotify.alarm.domain

/**
 * Decides, before (re)scheduling an alarm, whether a ring it owed never happened (phone off,
 * process killed mid-ring, service could not start) — pure, so the rules are unit-tested.
 */
object RingBookkeeping {

    /** A ring due less than this long ago may still be on its way to the receiver. */
    const val IN_FLIGHT_GRACE_MS = 60_000L

    /** "Missed alarm" is only reported for rings this recent. */
    const val MISSED_REPORT_WINDOW_MS = 2 * 60 * 60_000L

    sealed interface Check {
        /** A ring is due right now and may be in flight: leave the alarm alone. */
        data object InFlight : Check

        /**
         * Go on scheduling [alarm]. [missedAt] is set when a ring was owed and didn't happen
         * ([alarm] is then already ended); [reportMissed] says whether it's recent enough to tell.
         */
        data class Proceed(val alarm: PrayerAlarm, val missedAt: Long?, val reportMissed: Boolean) : Check
    }

    /**
     * @param ignoreInFlightGrace true right after boot: nothing can be in flight then, so a ring
     *   due a moment before the boot run is treated as missed instead of being left alone.
     */
    fun check(alarm: PrayerAlarm, nowMs: Long, ignoreInFlightGrace: Boolean = false): Check {
        val grace = if (ignoreInFlightGrace) 0L else IN_FLIGHT_GRACE_MS
        val snoozedUntil = alarm.snoozedUntil
        val nextRingAt = alarm.nextRingAt
        val missedAt: Long? = when {
            // The process died (or the service failed) while ringing.
            alarm.ringingSince != null -> alarm.ringingSince
            snoozedUntil != null && snoozedUntil <= nowMs - grace -> snoozedUntil
            snoozedUntil != null && snoozedUntil <= nowMs -> return Check.InFlight
            snoozedUntil == null && alarm.enabled && nextRingAt != null && nextRingAt <= nowMs - grace -> nextRingAt
            snoozedUntil == null && alarm.enabled && nextRingAt != null && nextRingAt <= nowMs -> return Check.InFlight
            else -> null
        }
        return if (missedAt == null) {
            Check.Proceed(alarm, missedAt = null, reportMissed = false)
        } else {
            Check.Proceed(alarm.endOfRing(), missedAt, reportMissed = nowMs - missedAt < MISSED_REPORT_WINDOW_MS)
        }
    }
}

/**
 * The ring is over (stopped, missed, or ended while snoozed): clears ring state so the next
 * regular ring is computed fresh, remembers which prayer day rang (so a later change of prayer
 * times can't ring it twice), and switches a one-time alarm off.
 */
fun PrayerAlarm.endOfRing(): PrayerAlarm = copy(
    snoozeCount = 0,
    snoozedUntil = null,
    ringingSince = null,
    lastRingPrayerEpochDay = nextRingPrayerEpochDay ?: lastRingPrayerEpochDay,
    nextRingAt = null,
    nextRingPrayerEpochDay = null,
    enabled = enabled && isRepeating
)

/** State reset for an alarm the user just saved or switched on. */
fun PrayerAlarm.freshStart(): PrayerAlarm = copy(
    enabled = true,
    skippedPrayerEpochDay = null,
    skipUntil = null,
    snoozedUntil = null,
    snoozeCount = 0,
    ringingSince = null,
    nextRingAt = null,
    nextRingPrayerEpochDay = null,
    lastRingPrayerEpochDay = null
)
