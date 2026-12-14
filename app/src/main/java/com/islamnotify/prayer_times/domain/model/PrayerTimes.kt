package com.islamnotify.prayer_times.domain.model

import java.time.format.DateTimeFormatter
import java.util.Locale

/** Display values belong to the selected prayer day. Scheduling retains the actual instants. */
data class PrayerTimes(val selected: PrayerDay, val days: List<PrayerDay>) {
    private fun time(type: PrayerTypes) = selected.times.getValue(type).format(HH_MM)

    val fajr get() = time(PrayerTypes.FAJR)
    val iqamaFajr get() = time(PrayerTypes.IQAMA_FAJR)
    val sunrise get() = time(PrayerTypes.SUNRISE)
    val duha get() = time(PrayerTypes.DUHA)
    val zuhr get() = time(PrayerTypes.ZUHR)
    val iqamaZuhr get() = time(PrayerTypes.IQAMA_ZUHR)
    val asr get() = time(PrayerTypes.ASR)
    val iqamaAsr get() = time(PrayerTypes.IQAMA_ASR)
    val sunset get() = time(PrayerTypes.SUNSET)
    val iqamaSunset get() = time(PrayerTypes.IQAMA_SUNSET)
    val isha get() = time(PrayerTypes.ISHA)
    val iqamaIsha get() = time(PrayerTypes.IQAMA_ISHA)
    val midnight get() = time(PrayerTypes.MIDNIGHT)
    val lastThird get() = time(PrayerTypes.LAST_THIRD)

    companion object {
        val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    }
}
