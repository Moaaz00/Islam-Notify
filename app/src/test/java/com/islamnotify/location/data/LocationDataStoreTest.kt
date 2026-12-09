package com.islamnotify.location.data

import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.islamnotify.location.domain.model.LocationData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Collections

class LocationDataStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore by lazy { testDataStore(tmp.root, scope) }
    private val store by lazy { LocationDataStore(dataStore) }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun nothingSaved() = runBlocking {
        assertNull(store.getLocation().first())
        assertNull(store.getStoredPlace())
    }

    @Test
    fun saveAndRead() = runBlocking {
        val place = StoredPlace("Cairo", "EG", 30.0, 31.0, "en")
        store.saveLocation(30.01, 31.01, place, timestamp = 42L)

        val location = store.getLocation().first()!!
        assertEquals(30.01, location.latitude, 0.0)
        assertEquals("Cairo", location.locationName)
        assertEquals("EG", location.countryCode)
        assertEquals(42L, location.timestamp)
        assertEquals(place, store.getStoredPlace())
    }

    /** The old store kept the previous name when a new one was null: a city's name next to another city's coordinates. */
    @Test
    fun nullNameRemovesTheOldName() = runBlocking {
        store.saveLocation(30.0, 31.0, StoredPlace("Cairo", "EG", 30.0, 31.0, "en"), 1L)
        store.saveLocation(21.4, 39.8, StoredPlace(null, "SA", null, null, null), 2L)

        val location = store.getLocation().first()!!
        assertNull(location.locationName)
        assertEquals("SA", location.countryCode)
        assertEquals(StoredPlace(null, "SA", null, null, null), store.getStoredPlace())
    }

    /** Data written by app versions before the name position/language keys existed. */
    @Test
    fun legacyData_nameIsTiedToSavedPosition_languageUnknown() = runBlocking {
        dataStore.edit {
            it[doublePreferencesKey("latitude")] = 30.0
            it[doublePreferencesKey("longitude")] = 31.0
            it[stringPreferencesKey("location_name")] = "Cairo"
            it[stringPreferencesKey("last_country_code")] = "EG"
            it[longPreferencesKey("location_timestamp")] = 7L
        }
        assertEquals(StoredPlace("Cairo", "EG", 30.0, 31.0, null), store.getStoredPlace())
        assertEquals("Cairo", store.getLocation().first()!!.locationName)
    }

    /** The prayer-schedule watcher (alarms branch) relies on the first save emitting. */
    @Test
    fun getLocation_emitsFirstSaveAndEverySave() = runBlocking {
        val seen = Collections.synchronizedList(mutableListOf<LocationData?>())
        val collector = scope.launch { store.getLocation().collect { seen += it } }

        waitUntil { seen.size == 1 }
        store.saveLocation(30.0, 31.0, StoredPlace("Cairo", "EG", 30.0, 31.0, "en"), 1L)
        waitUntil { seen.lastOrNull()?.timestamp == 1L }
        store.saveLocation(30.0, 31.0, StoredPlace("Cairo", "EG", 30.0, 31.0, "en"), 2L)
        waitUntil { seen.lastOrNull()?.timestamp == 2L }
        collector.cancel()

        assertEquals(listOf(null, 1L, 2L), seen.map { it?.timestamp })
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Thread.sleep(10)
        }
    }
}
