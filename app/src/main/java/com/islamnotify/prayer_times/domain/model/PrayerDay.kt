package com.islamnotify.prayer_times.domain.model

import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * All prayer-related times calculated for one [date], as real date-times.
 *
 * Unlike [PrayerTimes] (which stores "HH:mm" text for today only), each entry keeps its real date:
 * [PrayerTypes.MIDNIGHT] and [PrayerTypes.LAST_THIRD] belong to the night that follows this date's
 * Maghrib, so they usually fall on the next calendar day.
 *
 * Times are whole minutes and already include the user's minute adjustments, so they match what
 * the Home screen shows.
 */
data class PrayerDay(
    val date: LocalDate,
    val times: Map<PrayerTypes, ZonedDateTime>
) {
    operator fun get(type: PrayerTypes): ZonedDateTime? = times[type]
}
