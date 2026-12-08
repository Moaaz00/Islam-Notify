package com.islamnotify.alarm.domain

import kotlinx.coroutines.flow.Flow

interface AlarmRepository {
    fun observeAll(): Flow<List<PrayerAlarm>>
    suspend fun getAll(): List<PrayerAlarm>
    suspend fun get(id: Long): PrayerAlarm?
    /** Inserts when [PrayerAlarm.id] is 0, otherwise replaces. Returns the alarm's id. */
    suspend fun save(alarm: PrayerAlarm): Long
    suspend fun delete(id: Long)
}
