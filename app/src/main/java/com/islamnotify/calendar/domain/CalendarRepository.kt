package com.islamnotify.calendar.domain

import com.islamnotify.calendar.domain.model.CalendarMode
import kotlinx.coroutines.flow.Flow

interface CalendarRepository {
    suspend fun getHijriDate(): DateModel
    /** Saves the Hijri offset only; the calendar mode is saved with [saveCalendarMode]. */
    suspend fun saveConfig(transform: (DateConfig) -> DateConfig)
    suspend fun saveCalendarMode(mode: CalendarMode)
    suspend fun getConfig(): DateConfig
    fun observeConfig(): Flow<DateConfig>
}
