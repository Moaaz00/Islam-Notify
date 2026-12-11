package com.islamnotify.location.data

import com.islamnotify.location.domain.model.AutomaticLocationResult
import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.LocationResult
import com.islamnotify.location.domain.model.NamedPlace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
    private val dataStore by lazy { SwitchableDataStore(testDataStore(tmp.root, scope)) }
    private val store by lazy { LocationDataStore(dataStore) }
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
    fun online_firstFix_returnsImmediatelyWithoutBlockingOnLookup_thenFillsNameAndCountry() = runBlocking {
        online()
        device.currentFix = cairo
        val gate = CompletableDeferred<Unit>()
        places.gate = gate

        val result = repo.getCurrentLocation()

        // Coordinates are available right away without waiting for reverse geocoding.
        assertTrue(result is LocationResult.Success)
        assertEquals(cairo.latitude, (result as LocationResult.Success).locationData.latitude, 0.0)
        assertNull(result.locationData.locationName)
        assertFalse(repo.isLocating.value)

        // Once the lookup finishes, the saved place is updated with the name and country.
        gate.complete(Unit)
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }
        assertEquals("Cairo", repo.getCachedLocation()!!.locationName)
        assertEquals("EG", repo.getCachedLocation()!!.countryCode)
    }

    @Test
    fun useAutomatic_returnsImmediatelyWithoutBlockingOnLookup_thenFillsName() = runBlocking {
        online()
        device.currentFix = cairo
        val gate = CompletableDeferred<Unit>()
        places.gate = gate

        val result = repo.useAutomatic()

        assertTrue(result is AutomaticLocationResult.Found)
        assertEquals(cairo.latitude, (result as AutomaticLocationResult.Found).locationData.latitude, 0.0)
        assertNull(result.locationData.locationName)

        gate.complete(Unit)
        waitUntil { runBlocking { saved().name == "Cairo" } }
        assertEquals("Cairo", saved().name)
        assertEquals("EG", saved().countryCode)
    }

    /** The reported bug: a dropped connection turned the name into "Unknown". */
    @Test
    fun connectionDrops_atSamePlace_nameStays() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }

        offline()
        places.language = "ar" // forces a lookup even at the same spot
        val result = repo.getCurrentLocation()

        assertEquals("Cairo", result.name())
        assertEquals("EG", result.country())
        waitUntil { places.lookups.size == 2 }
        delay(50)
        assertEquals("Cairo", repo.getCachedLocation()!!.locationName)
    }

    /** The same name for the next fix in the background (notification/sounds/events workers). */
    @Test
    fun connectionDrops_backgroundWorker_nameStays() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }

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
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }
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
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }

        offline()
        device.currentFix = nasrCity
        assertEquals("Cairo", repo.getCurrentLocation().name())
        waitUntil { places.lookups.size == 2 }
        delay(50)

        places.answer = { _, _, lang -> PlaceLookup.Found("Nasr City", "EG", lang) }
        repo.getCurrentLocation()
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Nasr City" } }
        assertEquals("Nasr City", repo.getCachedLocation()!!.locationName)
        assertEquals(3, places.lookups.size)
    }

    /** Travelling offline must not show the previous city's name for the new place. */
    @Test
    fun travelledFar_offline_noWrongCityName_countryFromMobileNetwork() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }

        offline()
        places.networkCountry = "sa"
        device.currentFix = makkah
        val result = repo.getCurrentLocation()

        assertNull(result.name())
        assertEquals("SA", result.country())
        assertNull(repo.getCachedLocation()!!.locationName)
        waitUntil { places.lookups.size == 2 }
        delay(50)

        online()
        repo.getCurrentLocation()
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Makkah" } }
        assertEquals("Makkah", repo.getCachedLocation()!!.locationName)
    }

    @Test
    fun travelledFar_offline_noMobileNetwork_keepsLastCountry() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }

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
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }

        places.language = "ar"
        repo.getCurrentLocation()
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "القاهرة" } }
        assertEquals("القاهرة", repo.getCachedLocation()!!.locationName)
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
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "القاهرة" } }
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
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "القاهرة" } }

        offline()
        device.currentFix = makkah
        assertNull(repo.getCurrentLocation().name())
        waitUntil { places.lookups.size == 2 }
        delay(50)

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
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }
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

        assertTrue(repo.getCurrentLocation() is LocationResult.Success)
        waitUntil { runBlocking { repo.getCachedLocation()?.locationName == "Cairo" } }
        assertEquals("Cairo", repo.getCachedLocation()!!.locationName)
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

        val foreground = async(Dispatchers.IO) { repo.getCurrentLocation() }
        val workers = listOf(
            async(Dispatchers.IO) { repo.getLastKnownLocation() },
            async(Dispatchers.IO) { repo.getLastKnownLocation() },
            async(Dispatchers.IO) { repo.getLastKnownLocation() }
        )
        // Main screen returns immediately; workers wait for the shared lookup.
        assertTrue(foreground.await() is LocationResult.Success)
        delay(200)
        gate.complete(Unit)
        val workerResults = workers.awaitAll()

        assertEquals(1, places.lookups.size)
        workerResults.forEach { assertEquals("Cairo", it.name()) }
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
        waitUntil { crash.logs.isNotEmpty() }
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

    // ===== Chosen city =====

    private val alexandria = NamedPlace("Alexandria", "eg", 31.2001, 29.9187, "en")

    private suspend fun saved() = store.getSavedLocation().first()!!

    @Test
    fun chosenCity_isSavedAsChosen_withNormalizedCountry() = runBlocking {
        assertTrue(repo.chooseCity(alexandria))

        val saved = saved()
        assertEquals(LocationMode.CHOSEN_CITY, saved.mode)
        assertEquals("Alexandria", saved.name)
        assertEquals("EG", saved.countryCode)
        assertEquals(31.2001, saved.latitude, 0.0)
    }

    /** Workers and the main screen get the city; no position is read, nothing is looked up or saved. */
    @Test
    fun chosenCity_everyCallReturnsIt_withoutReadingThePosition() = runBlocking {
        online()
        device.currentFix = cairo
        device.last = cairo
        repo.chooseCity(alexandria)
        val chosenAt = saved().updatedAt
        Thread.sleep(5)

        val current = repo.getCurrentLocation()
        val lastKnown = repo.getLastKnownLocation()

        assertEquals("Alexandria", current.name())
        assertEquals("Alexandria", lastKnown.name())
        assertEquals(0, device.currentCalls.get())
        assertEquals(0, device.lastKnownCalls.get())
        assertTrue(places.lookups.isEmpty())
        assertEquals(chosenAt, saved().updatedAt)
        assertEquals(chosenAt, (current as LocationResult.Success).locationData.timestamp)
    }

    @Test
    fun chosenCity_evenWithoutPermission_isASuccess() = runBlocking {
        repo.chooseCity(alexandria)
        device.cause = LocationFailureCause.PERMISSION_DENIED

        assertEquals("Alexandria", repo.getCurrentLocation().name())
        assertEquals("Alexandria", repo.getLastKnownLocation().name())
    }

    /** A position asked for before the city was chosen must not replace the city when it arrives. */
    @Test
    fun positionInFlight_whenCityIsChosen_isDropped() = runBlocking {
        online()
        device.currentFix = cairo
        device.currentGate = CompletableDeferred()

        val inFlight = async(Dispatchers.IO) { repo.getCurrentLocation() }
        device.currentEntered.await()
        repo.chooseCity(alexandria)
        device.currentGate!!.complete(Unit)

        assertEquals("Alexandria", inFlight.await().name())
        assertEquals(LocationMode.CHOSEN_CITY, saved().mode)
        assertEquals("Alexandria", saved().name)
    }

    @Test
    fun useAutomatic_inFlight_whenCityIsChosen_isSuperseded() = runBlocking {
        online()
        device.currentFix = cairo
        device.currentGate = CompletableDeferred()

        val inFlight = async(Dispatchers.IO) { repo.useAutomatic() }
        device.currentEntered.await()
        repo.chooseCity(alexandria)
        device.currentGate!!.complete(Unit)

        assertEquals(AutomaticLocationResult.Superseded, inFlight.await())
        assertEquals("Alexandria", saved().name)
        assertEquals(LocationMode.CHOSEN_CITY, saved().mode)
    }

    @Test
    fun useAutomatic_found_leavesTheCity_whichGoesToRecent() = runBlocking {
        online()
        repo.chooseCity(alexandria)
        device.currentFix = cairo

        val result = repo.useAutomatic()

        assertTrue(result is AutomaticLocationResult.Found)
        assertEquals(LocationMode.AUTOMATIC, saved().mode)
        assertEquals(listOf("Alexandria"), store.getRecentPlaces().first().map { it.name })
        waitUntil { runBlocking { saved().name == "Cairo" } }
        assertEquals("Cairo", saved().name)
    }

    /** Automatic takes effect only once a position is found: until then the city stays. */
    @Test
    fun useAutomatic_noPosition_keepsTheCity() = runBlocking {
        online()
        repo.chooseCity(alexandria)
        val before = saved()
        device.currentFix = null
        device.last = null

        assertEquals(AutomaticLocationResult.Failed(LocationFailureCause.GENERIC_ERROR), repo.useAutomatic())
        assertEquals(before, saved())
    }

    @Test
    fun useAutomatic_noPermissionOrLocationOff_keepsTheCity() = runBlocking {
        repo.chooseCity(alexandria)
        val before = saved()

        device.cause = LocationFailureCause.PERMISSION_DENIED
        assertEquals(AutomaticLocationResult.Failed(LocationFailureCause.PERMISSION_DENIED), repo.useAutomatic())
        device.cause = LocationFailureCause.GPS_DISABLED
        assertEquals(AutomaticLocationResult.Failed(LocationFailureCause.GPS_DISABLED), repo.useAutomatic())
        assertEquals(before, saved())
        assertEquals(0, device.currentCalls.get())
    }

    /** A failed refresh never moves "last updated". */
    @Test
    fun automatic_failedFix_keepsTheUpdateTime() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        val updatedAt = saved().updatedAt
        Thread.sleep(5)

        device.currentFix = null
        device.last = null
        repo.getCurrentLocation()
        repo.useAutomatic()
        device.cause = LocationFailureCause.PERMISSION_DENIED
        repo.getCurrentLocation()
        repo.getLastKnownLocation()

        assertEquals(updatedAt, saved().updatedAt)
    }

    @Test
    fun choosingCities_keepsEarlierPlacesInRecent() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        waitUntil { runBlocking { saved().name == "Cairo" } }

        repo.chooseCity(alexandria)
        assertEquals(listOf("Cairo"), repo.observeRecentPlaces().first().map { it.name })

        repo.chooseCity(NamedPlace("Makkah", "SA", 21.4225, 39.8262, "en"))
        assertEquals(listOf("Alexandria", "Cairo"), repo.observeRecentPlaces().first().map { it.name })

        // Picking a recent place again takes it out of the list.
        repo.chooseCity(alexandria)
        assertEquals(listOf("Makkah", "Cairo"), repo.observeRecentPlaces().first().map { it.name })
    }

    @Test
    fun isLocating_onlyWhileAPositionIsFound() = runBlocking {
        online()
        device.currentFix = cairo
        device.currentGate = CompletableDeferred()
        assertFalse(repo.isLocating.value)

        val call = async(Dispatchers.IO) { repo.getCurrentLocation() }
        device.currentEntered.await()
        assertTrue(repo.isLocating.value)
        device.currentGate!!.complete(Unit)
        call.await()

        assertFalse(repo.isLocating.value)
    }

    @Test
    fun accessProblem_comesFromTheDevice() {
        assertNull(repo.accessProblem())
        device.cause = LocationFailureCause.GPS_DISABLED
        assertEquals(LocationFailureCause.GPS_DISABLED, repo.accessProblem())
    }

    @Test
    fun chosenCity_breadcrumbsContainNoLocationData() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        repo.chooseCity(alexandria)
        repo.useAutomatic()

        val forbidden = listOf("Cairo", "Alexandria", "\\bEG\\b", "30\\.0", "31\\.2", "29\\.9").map { Regex(it) }
        crash.logs.forEach { log ->
            forbidden.forEach { assertFalse("'$log' leaks '$it'", it.containsMatchIn(log)) }
        }
        assertTrue(crash.nonFatals.isEmpty())
    }

    @Test
    fun useAutomatic_saveFails_isFailed_andTheCityStays() = runBlocking {
        online()
        repo.chooseCity(alexandria)
        val before = saved()
        device.currentFix = cairo
        dataStore.failWrites = true

        assertEquals(AutomaticLocationResult.Failed(LocationFailureCause.GENERIC_ERROR), repo.useAutomatic())
        dataStore.failWrites = false
        assertEquals(before, saved())
    }

    @Test
    fun chooseCity_invalidOrUnsaved_returnsFalse_andChangesNothing() = runBlocking {
        online()
        device.currentFix = cairo
        repo.getCurrentLocation()
        waitUntil { runBlocking { saved().name == "Cairo" } }
        val before = saved()

        assertFalse(repo.chooseCity(alexandria.copy(latitude = 91.0)))
        assertFalse(repo.chooseCity(alexandria.copy(longitude = Double.NaN)))
        assertFalse(repo.chooseCity(alexandria.copy(name = "  ")))
        dataStore.failWrites = true
        assertFalse(repo.chooseCity(alexandria))
        dataStore.failWrites = false

        assertEquals(before, saved())
    }

    /** The user picks a city while the automatic position is still being named. */
    @Test
    fun useAutomatic_cityChosenWhileNaming_lateLookupIsDropped_andTheCityWins() = runBlocking {
        online()
        device.currentFix = cairo
        val gate = CompletableDeferred<Unit>()
        places.gate = gate

        assertTrue(repo.useAutomatic() is AutomaticLocationResult.Found)
        waitUntil { places.lookups.isNotEmpty() }
        // Choosing a city does not block on the in-flight reverse geocode.
        assertTrue(repo.chooseCity(alexandria))
        gate.complete(Unit)
        delay(100)

        assertEquals(LocationMode.CHOSEN_CITY, saved().mode)
        assertEquals("Alexandria", saved().name)
        assertTrue(repo.observeRecentPlaces().first().isEmpty())
    }

    /** A worker's first-run request in flight while the user picks a city in the intro. */
    @Test
    fun firstRunFixInFlight_whenCityIsChosen_isDropped() = runBlocking {
        online()
        device.currentFix = cairo
        device.currentGate = CompletableDeferred()

        val worker = async(Dispatchers.IO) { repo.getLastKnownLocation() }
        device.currentEntered.await()
        assertFalse(repo.isLocating.value) // background work never shows "Locating…"
        repo.chooseCity(alexandria)
        device.currentGate!!.complete(Unit)

        assertEquals("Alexandria", worker.await().name())
        assertEquals("Alexandria", saved().name)
        assertEquals(LocationMode.CHOSEN_CITY, saved().mode)
    }

    /** The current place never shows as recent, even when an automatic fix moves onto a listed one. */
    @Test
    fun recentPlaces_neverIncludeTheCurrentPlace() = runBlocking {
        online()
        repo.chooseCity(alexandria)
        device.currentFix = cairo
        repo.useAutomatic()
        assertEquals(listOf("Alexandria"), repo.observeRecentPlaces().first().map { it.name })

        // The user travels to Alexandria; the automatic place is named Alexandria.
        places.answer = { _, _, lang -> PlaceLookup.Found("Alexandria", "EG", lang) }
        device.currentFix = DeviceFix(31.2001, 29.9187)
        repo.getCurrentLocation()
        waitUntil { runBlocking { saved().name == "Alexandria" } }

        assertTrue(repo.observeRecentPlaces().first().isEmpty())
    }

    @Test
    fun useAutomatic_inAutomaticMode_refreshes_andLeavesRecentAlone() = runBlocking {
        online()
        repo.chooseCity(alexandria)
        device.currentFix = cairo
        repo.useAutomatic()
        waitUntil { runBlocking { saved().name == "Cairo" } }
        val recent = repo.observeRecentPlaces().first()

        device.currentFix = makkah
        val result = repo.useAutomatic()

        assertTrue(result is AutomaticLocationResult.Found)
        waitUntil { runBlocking { saved().name == "Makkah" } }
        assertEquals("Makkah", saved().name)
        assertEquals(LocationMode.AUTOMATIC, saved().mode)
        assertEquals(recent, repo.observeRecentPlaces().first())
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Thread.sleep(10)
        }
    }
}
