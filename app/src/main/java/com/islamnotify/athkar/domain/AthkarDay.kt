package com.islamnotify.athkar.domain

import com.islamnotify.athkar.domain.model.AthkarPrayer
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * The "athkar day": progress belongs to a day that starts at Fajr, not at midnight, so sleep
 * athkar said at 00:30 (or waking athkar before Fajr) still count for the same night.
 */
object AthkarDay {

    /** Day start used while no prayer times are known (no saved location yet). */
    val FALLBACK_START: LocalTime = LocalTime.of(3, 0)

    /**
     * The athkar day [now] belongs to.
     * @param fajrOfCalendarDay Fajr on [now]'s calendar date, or null if unknown.
     */
    fun dateOf(now: ZonedDateTime, fajrOfCalendarDay: ZonedDateTime?): LocalDate {
        val start = fajrOfCalendarDay ?: now.toLocalDate().atTime(FALLBACK_START).atZone(now.zone)
        return if (now.isBefore(start)) now.toLocalDate().minusDays(1) else now.toLocalDate()
    }

    /**
     * The prayer whose after-prayer athkar are due at [now]: the latest prayer that has started.
     * @param times the five prayers of the athkar day [now] belongs to; null if unknown.
     * @return null when [times] is unknown, so the caller can fall back to the first prayer.
     */
    fun currentPrayer(now: ZonedDateTime, times: Map<AthkarPrayer, ZonedDateTime>?): AthkarPrayer? {
        if (times.isNullOrEmpty()) return null
        return AthkarPrayer.entries
            .filter { prayer -> times[prayer]?.let { !it.isAfter(now) } == true }
            .lastOrNull()
            ?: AthkarPrayer.FAJR
    }

    /** Key under which progress is stored: the athkar day, plus the prayer for per-prayer lists. */
    fun sessionKey(date: LocalDate, prayer: AthkarPrayer?): String =
        if (prayer == null) date.toString() else "$date#${prayer.key}"

    /** The athkar day encoded in a [sessionKey], or null if the key is malformed. */
    fun dateOfSessionKey(key: String): LocalDate? =
        runCatching { LocalDate.parse(key.substringBefore('#')) }.getOrNull()
}
