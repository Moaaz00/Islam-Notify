package com.islamnotify.location.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.islamnotify.location.di.LocationDataModules
import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.domain.model.SavedLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject

// No android.* calls in here: it is unit-tested on the JVM.
class LocationDataStore @Inject constructor(
    @param:LocationDataModules.LocationPrefs private val dataStore: DataStore<Preferences>
) {

    private object Keys {
        val LATITUDE = doublePreferencesKey("latitude")
        val LONGITUDE = doublePreferencesKey("longitude")
        val NAME = stringPreferencesKey("location_name")
        val LAST_COUNTRY_CODE = stringPreferencesKey("last_country_code")
        val TIMESTAMP = longPreferencesKey("location_timestamp")

        // Where, and in which language, NAME was looked up. Absent in data saved before they existed.
        val NAME_LATITUDE = doublePreferencesKey("location_name_latitude")
        val NAME_LONGITUDE = doublePreferencesKey("location_name_longitude")
        val NAME_LANGUAGE = stringPreferencesKey("location_name_language")

        // A LocationMode name. Absent in data saved before chosen cities existed: automatic.
        val MODE = stringPreferencesKey("location_mode")

        // JSON list of RecentPlaceJson, newest first.
        val RECENT_PLACES = stringPreferencesKey("recent_places")
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** A read error (unreadable file) is treated as "nothing saved" instead of crashing the caller. */
    private val prefs: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    /**
     * Saves a position together with the place that goes with it and its [mode], in one atomic
     * write. Every field is written as given (null removes it), so a name can never outlive the
     * position it belongs to. [recentPlaces] replaces the recent list in the same write; null keeps it.
     */
    suspend fun saveLocation(
        latitude: Double,
        longitude: Double,
        place: StoredPlace,
        timestamp: Long,
        mode: LocationMode = LocationMode.AUTOMATIC,
        recentPlaces: List<NamedPlace>? = null
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.LATITUDE] = latitude
            prefs[Keys.LONGITUDE] = longitude
            prefs[Keys.TIMESTAMP] = timestamp
            prefs[Keys.MODE] = mode.name
            if (recentPlaces != null) {
                prefs[Keys.RECENT_PLACES] = json.encodeToString(recentPlaces.map { it.toJson() })
            }
            prefs.setOrRemove(Keys.NAME, place.name)
            prefs.setOrRemove(Keys.LAST_COUNTRY_CODE, place.countryCode)
            prefs.setOrRemove(Keys.NAME_LATITUDE, place.nameLatitude)
            prefs.setOrRemove(Keys.NAME_LONGITUDE, place.nameLongitude)
            prefs.setOrRemove(Keys.NAME_LANGUAGE, place.nameLanguageTag)
        }
    }

    /**
     * The saved location, or null while none is saved. Emits on every save (each save has a new
     * timestamp), including the first one.
     */
    fun getLocation(): Flow<LocationData?> {
        return prefs.map { prefs ->
            val latitude = prefs[Keys.LATITUDE]
            val longitude = prefs[Keys.LONGITUDE]
            val timestamp = prefs[Keys.TIMESTAMP]

            if (latitude == null || longitude == null || timestamp == null) {
                return@map null
            }

            LocationData(
                latitude = latitude,
                longitude = longitude,
                locationName = prefs[Keys.NAME],
                countryCode = prefs[Keys.LAST_COUNTRY_CODE],
                timestamp = timestamp
            )
        }.distinctUntilChanged()
    }

    /** The saved place, or null while no location is saved. */
    suspend fun getStoredPlace(): StoredPlace? {
        val prefs = prefs.first()
        val latitude = prefs[Keys.LATITUDE] ?: return null
        val longitude = prefs[Keys.LONGITUDE] ?: return null
        val name = prefs[Keys.NAME]
        val nameLatitude = prefs[Keys.NAME_LATITUDE]
        val nameLongitude = prefs[Keys.NAME_LONGITUDE]
        val hasNamePosition = nameLatitude != null && nameLongitude != null

        return StoredPlace(
            name = name,
            countryCode = prefs[Keys.LAST_COUNTRY_CODE],
            // Saved by an older version: the best guess is that the name belongs to the saved
            // position. Its language is unknown, so the next fix looks the name up again when it can.
            nameLatitude = if (hasNamePosition) nameLatitude else latitude.takeIf { name != null },
            nameLongitude = if (hasNamePosition) nameLongitude else longitude.takeIf { name != null },
            nameLanguageTag = prefs[Keys.NAME_LANGUAGE]
        )
    }

    /** The saved location with its mode, or null while none is saved. */
    fun getSavedLocation(): Flow<SavedLocation?> {
        return prefs.map { prefs ->
            val latitude = prefs[Keys.LATITUDE]
            val longitude = prefs[Keys.LONGITUDE]
            val timestamp = prefs[Keys.TIMESTAMP]

            if (latitude == null || longitude == null || timestamp == null) {
                return@map null
            }

            SavedLocation(
                latitude = latitude,
                longitude = longitude,
                name = prefs[Keys.NAME],
                countryCode = prefs[Keys.LAST_COUNTRY_CODE],
                updatedAt = timestamp,
                mode = prefs.mode(),
                nameLanguageTag = prefs[Keys.NAME_LANGUAGE]
            )
        }.distinctUntilChanged()
    }

    /** Earlier places, newest first. An unreadable list reads as empty. */
    fun getRecentPlaces(): Flow<List<NamedPlace>> {
        return prefs.map { prefs -> prefs[Keys.RECENT_PLACES]?.let(::decodeRecentPlaces).orEmpty() }
            .distinctUntilChanged()
    }

    fun getCountryCode(): Flow<String?> {
        return prefs.map { prefs -> prefs[Keys.LAST_COUNTRY_CODE] }.distinctUntilChanged()
    }

    private fun Preferences.mode(): LocationMode =
        LocationMode.entries.firstOrNull { it.name == this[Keys.MODE] } ?: LocationMode.AUTOMATIC

    private fun decodeRecentPlaces(text: String): List<NamedPlace> = try {
        json.decodeFromString<List<RecentPlaceJson>>(text).map { it.toPlace() }
    } catch (_: IllegalArgumentException) {
        // SerializationException (malformed or unexpected JSON) is one.
        emptyList()
    }

    private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else this[key] = value
    }
}

/** Stored form of a [NamedPlace]. Field names are part of the saved data: never rename them. */
@Serializable
private data class RecentPlaceJson(
    val name: String,
    val countryCode: String? = null,
    val latitude: Double,
    val longitude: Double,
    val languageTag: String? = null
) {
    fun toPlace() = NamedPlace(name, countryCode, latitude, longitude, languageTag)
}

private fun NamedPlace.toJson() = RecentPlaceJson(name, countryCode, latitude, longitude, languageTag)
