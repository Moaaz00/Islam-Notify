package com.islamnotify.warnings.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import com.islamnotify.warnings.di.WarningsModule
import com.islamnotify.warnings.domain.MeasuredDelays
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/**
 * The latest battery episode, kept after its delays are pruned from the log (it lasts 14 days
 * after its last delay). No android.* calls in here: it is unit-tested on the JVM.
 */
class BatteryEpisodeStore @Inject constructor(
    @param:WarningsModule.StatusPrefs private val dataStore: DataStore<Preferences>
) {
    suspend fun episode(): MeasuredDelays? = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            val start = prefs[START] ?: return@map null
            val last = prefs[LAST] ?: return@map null
            MeasuredDelays(episodeStart = start, lastDelayAt = last)
        }
        .first()

    suspend fun save(episode: MeasuredDelays) {
        dataStore.edit {
            it[START] = episode.episodeStart
            it[LAST] = episode.lastDelayAt
        }
    }

    private companion object {
        val START = longPreferencesKey("battery_episode_start")
        val LAST = longPreferencesKey("battery_episode_last")
    }
}
