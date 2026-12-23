package com.islamnotify.qibla.data.location

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.islamnotify.qibla.di.QiblaModule
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.QiblaLocationState
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Atomic snapshot of the persisted Qibla location state together with its optional display label.
 */
data class PersistedQiblaLocation(
    val state: QiblaLocationState = QiblaLocationState(),
    val label: String? = null,
)

/**
 * Pure-Kotlin repository contract for persisting the Qibla screen's selected/pinned location so
 * reopening the app offline starts right on the saved neighborhood and bearing.
 */
interface QiblaLocationRepository {
    /** Stream of persisted [QiblaLocationState] (selected coordinates + manual-pin flag). */
    val state: Flow<QiblaLocationState>

    /** Stream combining [state] and optional [PersistedQiblaLocation.label] atomically. */
    val persistedLocation: Flow<PersistedQiblaLocation>

    /** Persists [point] as a manually pinned location (`isLocationManuallyPinned = true`). */
    suspend fun savePinnedLocation(point: GeoPoint, label: String?)

    /** Persists [point] as a GPS-derived selection (`isLocationManuallyPinned = false`). */
    suspend fun saveGpsSelection(point: GeoPoint, label: String?)

    /** Clears the manual pin flag so future GPS fixes can update the active location again. */
    suspend fun clearManualPin()
}

/**
 * Preferences DataStore implementation of [QiblaLocationRepository].
 *
 * Intentionally free of `android.*` imports to match repo conventions (`LocationDataStore`).
 */
@Singleton
class QiblaLocationStore @Inject constructor(
    @param:QiblaModule.QiblaLocationPrefs private val dataStore: DataStore<Preferences>,
) : QiblaLocationRepository {

    private object Keys {
        val LATITUDE = doublePreferencesKey("qibla_selected_latitude")
        val LONGITUDE = doublePreferencesKey("qibla_selected_longitude")
        val LABEL = stringPreferencesKey("qibla_location_label")
        val IS_MANUALLY_PINNED = booleanPreferencesKey("qibla_is_location_manually_pinned")
    }

    private val prefs: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    override val persistedLocation: Flow<PersistedQiblaLocation> = prefs.map { p ->
        val lat = p[Keys.LATITUDE]
        val lng = p[Keys.LONGITUDE]
        val point = if (lat != null && lng != null) {
            GeoPoint(lat, lng).takeIf { it.isValid() }
        } else {
            null
        }
        val isPinned = point != null && (p[Keys.IS_MANUALLY_PINNED] ?: false)
        val label = p[Keys.LABEL]?.trim()?.takeIf { it.isNotEmpty() }
        PersistedQiblaLocation(
            state = QiblaLocationState(
                selectedLocation = point,
                isLocationManuallyPinned = isPinned,
            ),
            label = if (point != null) label else null,
        )
    }.distinctUntilChanged()

    override val state: Flow<QiblaLocationState> = persistedLocation
        .map { it.state }
        .distinctUntilChanged()

    override suspend fun savePinnedLocation(point: GeoPoint, label: String?) {
        if (!point.isValid()) return
        dataStore.edit { prefs ->
            prefs[Keys.LATITUDE] = point.latitude
            prefs[Keys.LONGITUDE] = point.longitude
            prefs[Keys.IS_MANUALLY_PINNED] = true
            prefs.setOrRemove(Keys.LABEL, label?.trim()?.takeIf { it.isNotEmpty() })
        }
    }

    override suspend fun saveGpsSelection(point: GeoPoint, label: String?) {
        if (!point.isValid()) return
        dataStore.edit { prefs ->
            prefs[Keys.LATITUDE] = point.latitude
            prefs[Keys.LONGITUDE] = point.longitude
            prefs[Keys.IS_MANUALLY_PINNED] = false
            prefs.setOrRemove(Keys.LABEL, label?.trim()?.takeIf { it.isNotEmpty() })
        }
    }

    override suspend fun clearManualPin() {
        dataStore.edit { prefs ->
            prefs[Keys.IS_MANUALLY_PINNED] = false
        }
    }

    private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else this[key] = value
    }
}
