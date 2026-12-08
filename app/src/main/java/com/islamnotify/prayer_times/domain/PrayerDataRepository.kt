package com.islamnotify.prayer_times.domain

import com.islamnotify.prayer_times.domain.model.PrayerConfig
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import java.time.LocalDate

interface PrayerDataRepository {
    suspend fun getPrayerDataForToday(
        latitude: Double,
        longitude: Double,
        countryCode: String?
    ): PrayerDataResult

    /**
     * Calculates the prayer times of [date] without touching the cache. The cache holds *today's*
     * times and is read by notifications, so this must never write to it, and it must never fall
     * back to it either (the cached times belong to another day).
     */
    suspend fun getPrayerTimesForDate(
        date: LocalDate,
        latitude: Double,
        longitude: Double,
        countryCode: String?
    ): PrayerDataResult
    suspend fun getPrayerConfig(countryCode: String?): PrayerConfig
    suspend fun savePrayerConfig(prayerConfig: PrayerConfig)
    suspend fun loadInitialData(): PrayerTimes?
}