package com.islamnotify.location.data

import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocationRepositoryImplTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val device = FakeDeviceLocationSource()
    private val places = FakePlaceInfoSource()
    private val crash = FakeCrashReporter()
    private val store by lazy { LocationDataStore(testDataStore(tmp.root, scope)) }
    private val repo by lazy { LocationRepositoryImpl(device, places, store, crash) }

    private val cairo = DeviceFix(30.0444, 31.2357)
    private val cairoNearby = DeviceFix(30.0480, 31.2357) // ~400 m north
    private val nasrCity = DeviceFix(30.0566, 31.3300) // ~9 km east
    private val makkah = DeviceFix(21.4225, 39.8262)

    private fun online() {
        places.answer = { lat, _, lang ->
            when {
                lat > 25 && lang == "ar" -> PlaceLookup.Found("القاهرة", "EG", lang)
                lat > 25 -> PlaceLookup.Found("Cairo", "EG", lang)
                else -> PlaceLookup.Found("Makkah", "SA", lang)
            }
        }
    }

    private fun offline() {
        places.answer = null
    }

    private fun LocationResult.name() = (this as LocationResult.Success).locationData.locationName
    private fun LocationResult.country() = (this as LocationResult.Success).locationData.countryCode

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun online_firstFix_savesNameAndCountry() = runBlocking {
        online()
        device.currentFix = cairo

        val result = repo.getCurrentLocation()

        assertEquals("Cairo", result.name())
        assertEquals("EG", result.country())
        assertEquals("Cairo", repo.getCachedLocation()!!.locationName)
    }

    /** The reported bug: a dropped connection turned the name into "Unknown". */
    @Test
    fun connectionDrops_atSamePlace_nameStays() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()

        offline()
        places.language = "ar" // forces a lookup even at the same spot
        val result = repo.getCurrentLocation()

        assertEquals("Cairo", result.name())
        assertEquals("EG", result.country())
        assertEquals("Cairo", repo.getCachedLocation()!!.locationName)
    }

    /** The same name for the next fix in the background (notification/sounds/events workers). */
    @Test
    fun connectionDrops_backgroundWorker_nameStays() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()

        offline()
        device.last = nasrCity // moved 9 km: a lookup is attempted and fails
        val result = repo.getLastKnownLocation()

        assertEquals("Cairo", result.name())
        assertEquals("EG", result.country())
    }

    @Test
    fun samePlace_sameLanguage_noNetworkLookup() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        assertEquals(1, places.lookups.size)

        device.currentFix = cairoNearby
        device.last = cairoNearby
        repo.getCurrentLocation()
        repo.getLastKnownLocation()

        assertEquals(1, places.lookups.size)
    }

    @Test
    fun movedWithinArea_lookupFails_retriedNextTimeAndUpdated() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()

        offline()
        device.currentFix = nasrCity
        assertEquals("Cairo", repo.getCurrentLocation().name())

        places.answer = { _, _, lang -> PlaceLookup.Found("Nasr City", "EG", lang) }
        assertEquals("Nasr City", repo.getCurrentLocation().name())
        assertEquals(3, places.lookups.size)
    }

    /** Travelling offline must not show the previous city's name for the new place. */
    @Test
    fun travelledFar_offline_noWrongCityName_countryFromMobileNetwork() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()

        offline()
        places.networkCountry = "sa"
        device.currentFix = makkah
        val result = repo.getCurrentLocation()

        assertNull(result.name())
        assertEquals("SA", result.country())
        assertNull(repo.getCachedLocation()!!.locationName)

        online()
        assertEquals("Makkah", repo.getCurrentLocation().name())
    }

    @Test
    fun travelledFar_offline_noMobileNetwork_keepsLastCountry() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()

        offline()
        device.currentFix = makkah
        val result = repo.getCurrentLocation()

        assertNull(result.name())
        assertEquals("EG", result.country())
    }

    @Test
    fun languageChanged_foreground_namesInNewLanguage() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()

        places.language = "ar"
        assertEquals("القاهرة", repo.getCurrentLocation().name())
        assertEquals("ar", places.lookups.last())
    }

    /**
     * A background process may not know the app's language yet (it reports the system language).
     * It must neither re-look-up the name for that nor rename it in another language.
     */
    @Test
    fun background_keepsTheSavedNamesLanguage() = runBlocking {
        online()
        places.language = "ar"
        device.currentFix = cairo
        repo.getCurrentLocation()
        assertEquals(1, places.lookups.size)

        places.language = "en" // what a background process would report
        device.last = cairoNearby
        assertEquals("القاهرة", repo.getLastKnownLocation().name())
        assertEquals(1, places.lookups.size)

        device.last = nasrCity // moved: looked up again, still in the saved name's language
        repo.getLastKnownLocation()
        assertEquals("ar", places.lookups.last())
    }

    /** After travelling offline the name is unknown; a background lookup must still use the user's language. */
    @Test
    fun background_afterOfflineTravel_looksUpInTheUsersLanguage() = runBlocking {
        online()
        places.language = "ar"
        device.currentFix = cairo
        repo.getCurrentLocation()

        offline()
        device.currentFix = makkah
        assertNull(repo.getCurrentLocation().name())

        online()
        places.language = "en" // what a background process would report
        device.last = makkah
        repo.getLastKnownLocation()
        assertEquals("ar", places.lookups.last())
    }

    /** First run: nothing saved and no last position. The workers must not fail. */
    @Test
    fun firstRun_noLastPosition_lastKnownAsksForCurrentPosition() = runBlocking {
        online()
        device.last = null
        device.currentFix = cairo

        val result = repo.getLastKnownLocation()

        assertEquals("Cairo", result.name())
        assertEquals(1, device.currentCalls.get())
    }

    @Test
    fun notFirstRun_noLastPosition_usesSavedWithoutNewRequest() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        device.currentCalls.set(0)

        device.last = null
        val result = repo.getLastKnownLocation()

        assertTrue(result is LocationResult.Stale)
        assertEquals(0, device.currentCalls.get())
        assertEquals("Cairo", (result as LocationResult.Stale).locationData.locationName)
    }

    @Test
    fun current_noFreshFix_fallsBackToLastKnown() = runBlocking {
        online()
        device.currentFix = null
        device.last = cairo

        assertEquals("Cairo", repo.getCurrentLocation().name())
    }

    @Test
    fun noPosition_withSaved_isStale_withoutSaved_isError() = runBlocking {
        assertEquals(
            LocationResult.Error(LocationFailureCause.GENERIC_ERROR),
            repo.getCurrentLocation()
        )

        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        device.currentFix = null

        val result = repo.getCurrentLocation()
        assertTrue(result is LocationResult.Stale)
        assertEquals(LocationFailureCause.GENERIC_ERROR, (result as LocationResult.Stale).failureCause)
    }

    @Test
    fun permissionDenied_returnsSavedLocation() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()

        device.cause = LocationFailureCause.PERMISSION_DENIED
        val result = repo.getCurrentLocation()

        assertEquals(LocationResult.Stale(repo.getCachedLocation()!!, LocationFailureCause.PERMISSION_DENIED), result)
    }

    @Test
    fun invalidCoordinates_areIgnored() = runBlocking {
        online()
        device.currentFix = DeviceFix(Double.NaN, 0.0)
        device.last = null

        assertEquals(LocationResult.Error(LocationFailureCause.GENERIC_ERROR), repo.getCurrentLocation())
        assertTrue(places.lookups.isEmpty())
    }

    /** Main screen + three workers start together: one lookup, not four racing ones. */
    @Test
    fun concurrentCallers_shareOneLookup() = runBlocking {
        online()
        device.currentFix = cairo
        device.last = cairo
        val gate = CompletableDeferred<Unit>()
        places.gate = gate

        val calls = listOf(
            async(Dispatchers.IO) { repo.getCurrentLocation() },
            async(Dispatchers.IO) { repo.getLastKnownLocation() },
            async(Dispatchers.IO) { repo.getLastKnownLocation() },
            async(Dispatchers.IO) { repo.getLastKnownLocation() }
        )
        delay(300)
        gate.complete(Unit)
        val results = calls.awaitAll()

        assertEquals(1, places.lookups.size)
        results.forEach { assertEquals("Cairo", it.name()) }
    }

    /** No location data in crash breadcrumbs. */
    @Test
    fun breadcrumbs_containNoLocationData() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        offline()
        places.networkCountry = "SA"
        device.currentFix = makkah
        repo.getCurrentLocation()
        device.cause = LocationFailureCause.GPS_DISABLED
        repo.getCurrentLocation()

        assertTrue(crash.logs.isNotEmpty())
        val forbidden = listOf("Cairo", "Makkah", "\\bEG\\b", "\\bSA\\b", "30\\.0", "31\\.2", "21\\.4", "39\\.8")
            .map { Regex(it) }
        crash.logs.forEach { log ->
            forbidden.forEach { assertFalse("'$log' leaks '$it'", it.containsMatchIn(log)) }
        }
        assertTrue(crash.nonFatals.isEmpty())
    }
}
