package com.islamnotify.calendar.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.islamnotify.calendar.di.CalendarModules
import com.islamnotify.calendar.domain.DateConfig
import com.islamnotify.calendar.domain.model.CalendarMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class CalendarDataStore @Inject constructor(
    @param:CalendarModules.CalendarPrefs val dataStore: DataStore<Preferences>
) {
    object Keys {
        val HIJRI_OFFSET = intPreferencesKey("hijri_offset")
        val CALENDAR_MODE = stringPreferencesKey("calendar_mode")
    }

    suspend fun saveConfig(config: DateConfig){
        dataStore.edit { preferences ->
            preferences[Keys.HIJRI_OFFSET] = config.hijriOffset
        }
    }

    /**
     * Writes only the mode key. Settings saves the Hijri offset through [saveConfig] with a
     * read-modify-write, so the mode must not be written there (and vice versa), or one screen
     * could undo the other's change.
     */
    suspend fun saveCalendarMode(mode: CalendarMode) {
        dataStore.edit { preferences ->
            preferences[Keys.CALENDAR_MODE] = mode.name
        }
    }

    fun getConfig(): Flow<DateConfig> {
        return dataStore.data.map { preferences ->
            DateConfig(
                hijriOffset = preferences[Keys.HIJRI_OFFSET] ?: 0,
                calendarMode = CalendarMode.entries.find { it.name == preferences[Keys.CALENDAR_MODE] }
                    ?: CalendarMode.HIJRI
            )
        }
    }
}