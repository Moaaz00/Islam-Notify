package com.islamnotify.prayer_times.util

import com.islamnotify.prayer_times.domain.model.PrayerData
import com.islamnotify.prayer_times.domain.model.PrayerEntities
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import com.islamnotify.prayer_times.domain.model.PrayerTypes

object PrayerUtils {
    fun PrayerTimes.toPrayersEntities(): PrayerEntities {
        fun entry(type: PrayerTypes): PrayerData {
            val time = selected.times.getValue(type)
            return PrayerData(type = type, time = time.format(PrayerTimes.HH_MM), millis = time.toInstant().toEpochMilli())
        }
        return PrayerEntities(
            fajr = entry(PrayerTypes.FAJR),
            iqamaFajr = entry(PrayerTypes.IQAMA_FAJR),
            sunrise = entry(PrayerTypes.SUNRISE),
            duha = entry(PrayerTypes.DUHA),
            zuhr = entry(PrayerTypes.ZUHR),
            iqamaZuhr = entry(PrayerTypes.IQAMA_ZUHR),
            asr = entry(PrayerTypes.ASR),
            iqamaAsr = entry(PrayerTypes.IQAMA_ASR),
            sunset = entry(PrayerTypes.SUNSET),
            iqamaSunset = entry(PrayerTypes.IQAMA_SUNSET),
            isha = entry(PrayerTypes.ISHA),
            iqamaIsha = entry(PrayerTypes.IQAMA_ISHA),
            midnight = entry(PrayerTypes.MIDNIGHT),
            lastThird = entry(PrayerTypes.LAST_THIRD),
            days = days
        )
    }
}
