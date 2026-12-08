package com.islamnotify.alarm.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * The single line under the clock on the ringing screen, or nothing.
 * The UI turns it into text and keeps the "in N min" part live.
 */
data class RingInfo(
    val kind: Kind,
    /** The prayer named in the line. */
    val prayer: PrayerTypes,
    /** The moment the line counts down to. */
    val target: ZonedDateTime,
    /** True when the line warns about an end that is less than [URGENT_MINUTES] away. */
    val urgent: Boolean
) {
    enum class Kind {
        /** "Fajr at 04:35 · in 10 min" (also used for iqama, duha, midnight, last third). */
        STARTS,
        /** "Sunrise at 05:50 · in 30 min" — sunrise is the end of Fajr time. */
        SUNRISE,
        /** "Fajr time ends at 05:50 · in 1 h 15 min". */
        TIME_ENDS,
        /** "Fajr at 04:35 · in 3 h 17 min" — time left for night prayer. */
        NIGHT_ENDS_AT_FAJR
    }

    companion object {
        const val URGENT_MINUTES = 15L
        /** Fixed-time alarms only mention a prayer whose time ends within this many minutes. */
        const val FIXED_ALARM_HORIZON_MINUTES = 60L

        /**
         * @param prayerDate the prayer day the current ring was calculated from (prayer alarms).
         */
        fun compute(
            alarm: PrayerAlarm,
            prayerDate: LocalDate?,
            now: ZonedDateTime,
            source: PrayerDaySource
        ): RingInfo? = when (alarm.kind) {
            AlarmKind.PRAYER -> prayerDate?.let { forPrayerAlarm(alarm.prayer, it, now, source) }
            AlarmKind.FIXED -> forFixedAlarm(now, source)
        }

        private fun forPrayerAlarm(
            prayer: PrayerTypes,
            prayerDate: LocalDate,
            now: ZonedDateTime,
            source: PrayerDaySource
        ): RingInfo? {
            val anchor = source.dayOf(prayerDate)?.get(prayer) ?: return null
            // Decided by "now", not by the rule's sign: a "before Fajr" alarm snoozed past Fajr
            // should switch to "Fajr time ends at …".
            if (now.isBefore(anchor)) {
                return if (prayer == PrayerTypes.SUNRISE) {
                    RingInfo(Kind.SUNRISE, PrayerTypes.SUNRISE, anchor, isUrgent(now, anchor))
                } else {
                    RingInfo(Kind.STARTS, prayer, anchor, urgent = false)
                }
            }
            if (prayer == PrayerTypes.SUNRISE) return null // no prayer is running out after sunrise

            val end = PrayerWindow.endOf(prayer, prayerDate, source) ?: return null
            if (!now.isBefore(end)) return null // rule landed after the prayer's time ended

            return if (prayer == PrayerTypes.MIDNIGHT || prayer == PrayerTypes.LAST_THIRD) {
                RingInfo(Kind.NIGHT_ENDS_AT_FAJR, PrayerTypes.FAJR, end, isUrgent(now, end))
            } else {
                RingInfo(Kind.TIME_ENDS, PrayerWindow.mainPrayerOf(prayer), end, isUrgent(now, end))
            }
        }

        private fun forFixedAlarm(now: ZonedDateTime, source: PrayerDaySource): RingInfo? {
            val today = now.toLocalDate()
            // Yesterday too: Isha's window ends at midnight, which can fall after 00:00.
            for (date in listOf(today.minusDays(1), today)) {
                val day = source.dayOf(date) ?: continue
                for ((start, endType) in PrayerWindow.MAIN_WINDOWS) {
                    val from = day[start] ?: continue
                    val end = day[endType] ?: continue
                    if (!now.isBefore(from) && now.isBefore(end) &&
                        Duration.between(now, end).toMinutes() < FIXED_ALARM_HORIZON_MINUTES
                    ) {
                        return RingInfo(Kind.TIME_ENDS, start, end, isUrgent(now, end))
                    }
                }
            }
            return null
        }

        private fun isUrgent(now: ZonedDateTime, end: ZonedDateTime) =
            Duration.between(now, end).toMinutes() < URGENT_MINUTES
    }
}
