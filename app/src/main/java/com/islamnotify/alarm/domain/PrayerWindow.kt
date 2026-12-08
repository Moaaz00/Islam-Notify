package com.islamnotify.alarm.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.prayer_times.domain.model.PrayerTypes.ASR
import com.islamnotify.prayer_times.domain.model.PrayerTypes.DUHA
import com.islamnotify.prayer_times.domain.model.PrayerTypes.FAJR
import com.islamnotify.prayer_times.domain.model.PrayerTypes.IQAMA_ASR
import com.islamnotify.prayer_times.domain.model.PrayerTypes.IQAMA_FAJR
import com.islamnotify.prayer_times.domain.model.PrayerTypes.IQAMA_ISHA
import com.islamnotify.prayer_times.domain.model.PrayerTypes.IQAMA_SUNSET
import com.islamnotify.prayer_times.domain.model.PrayerTypes.IQAMA_ZUHR
import com.islamnotify.prayer_times.domain.model.PrayerTypes.ISHA
import com.islamnotify.prayer_times.domain.model.PrayerTypes.LAST_THIRD
import com.islamnotify.prayer_times.domain.model.PrayerTypes.MIDNIGHT
import com.islamnotify.prayer_times.domain.model.PrayerTypes.SUNRISE
import com.islamnotify.prayer_times.domain.model.PrayerTypes.SUNSET
import com.islamnotify.prayer_times.domain.model.PrayerTypes.ZUHR
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * When a prayer's time ends:
 * Fajr → sunrise · Dhuhr → Asr · Asr → Maghrib · Maghrib → Isha · Isha → midnight ·
 * Duha → Dhuhr · Midnight & Last third → (next day's) Fajr. Iqamas share their prayer's window.
 * Sunrise itself is the end of Fajr time.
 */
object PrayerWindow {

    /** The prayer whose window [type] belongs to (iqama → its prayer). */
    fun mainPrayerOf(type: PrayerTypes): PrayerTypes = when (type) {
        IQAMA_FAJR -> FAJR
        IQAMA_ZUHR -> ZUHR
        IQAMA_ASR -> ASR
        IQAMA_SUNSET -> SUNSET
        IQAMA_ISHA -> ISHA
        else -> type
    }

    /** End of the window that [type] (on prayer day [prayerDate]) belongs to, or null. */
    fun endOf(type: PrayerTypes, prayerDate: LocalDate, source: PrayerDaySource): ZonedDateTime? {
        val day = source.dayOf(prayerDate) ?: return null
        return when (mainPrayerOf(type)) {
            FAJR, SUNRISE -> day[SUNRISE]
            DUHA -> day[ZUHR]
            ZUHR -> day[ASR]
            ASR -> day[SUNSET]
            SUNSET -> day[ISHA]
            ISHA -> day[MIDNIGHT]
            MIDNIGHT, LAST_THIRD -> source.dayOf(prayerDate.plusDays(1))?.get(FAJR)
            else -> null
        }
    }

    /** Windows a fixed-time alarm can warn about: (start, end) prayer pairs. */
    val MAIN_WINDOWS: List<Pair<PrayerTypes, PrayerTypes>> = listOf(
        FAJR to SUNRISE,
        ZUHR to ASR,
        ASR to SUNSET,
        SUNSET to ISHA,
        ISHA to MIDNIGHT
    )
}
