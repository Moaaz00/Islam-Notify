package com.islamnotify.prayer_times.domain

import com.islamnotify.prayer_times.domain.model.PrayerConfig
import java.time.LocalDate

interface PrayerDataRepository {
    suspend fun getPrayerDataForToday(
        latitude: Double,
        longitude: Double,
        countryCode: String?,
        preferCache: Boolean = false
    ): PrayerDataResult

    /** Calculates the requested date using current settings, without a time-string cache. */
    suspend fun getPrayerTimesForDate(
        date: LocalDate,
        latitude: Double,
        longitude: Double,
        countryCode: String?
    ): PrayerDataResult
    suspend fun getPrayerConfig(countryCode: String?): PrayerConfig
    suspend fun savePrayerConfig(prayerConfig: PrayerConfig)
}