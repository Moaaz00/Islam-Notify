package com.islamnotify.warnings.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import com.islamnotify.warnings.di.WarningsModule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/**
 * Home cards the user closed with "×": problem key to the time it may show again.
 * No android.* calls in here: it is unit-tested on the JVM.
 */
class StatusHideStore @Inject constructor(
    @param:WarningsModule.StatusPrefs private val dataStore: DataStore<Preferences>
) {
    val hidden: Flow<Map<String, Long>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            prefs.asMap().entries.mapNotNull { (key, value) ->
                if (key.name.startsWith(PREFIX) && value is Long) key.name.removePrefix(PREFIX) to value else null
            }.toMap()
        }
        .distinctUntilChanged()

    suspend fun hide(problemKey: String, until: Long) {
        dataStore.edit { it[keyOf(problemKey)] = until }
    }

    suspend fun forget(problemKeys: Set<String>) {
        if (problemKeys.isEmpty()) return
        dataStore.edit { prefs -> problemKeys.forEach { prefs.remove(keyOf(it)) } }
    }

    private fun keyOf(problemKey: String) = longPreferencesKey(PREFIX + problemKey)

    private companion object {
        const val PREFIX = "hidden_until:"
    }
}
