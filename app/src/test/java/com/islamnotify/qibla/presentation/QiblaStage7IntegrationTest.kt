package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.PersistedQiblaLocation
import com.islamnotify.qibla.data.location.QiblaAppLocationFix
import com.islamnotify.qibla.data.location.QiblaAppLocationSource
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.network.AndroidQiblaConnectivityObserver
import com.islamnotify.qibla.data.network.QiblaConnectivityObserver
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaStage7IntegrationTest {

    private class FakeSensorSource : QiblaSensorSource {
        var lastUpdatedLocation: GeoPoint? = null
        override fun capabilities(): DeviceSensorCapabilities = DeviceSensorCapabilities(
            hasMagnetometer = true,
            hasUncalibratedMagnetometer = true,
            hasRealGyroscope = true,
            hasRotationVector = true,
            hasGeomagneticRotationVector = true,
            hasAccelerometer = true,
        )

        override fun updateLocation(point: GeoPoint?) {
            lastUpdatedLocation = point
        }

        override fun headingReadings(): Flow<HeadingReading> = emptyFlow()
        override fun magneticHealthReports(): Flow<MagneticHealthReport> = emptyFlow()
        override fun gameRotationAzimuthDegrees(): Flow<Double> = emptyFlow()
    }

    private class FakeLocationRepository(
        initial: PersistedQiblaLocation = PersistedQiblaLocation(),
    ) : QiblaLocationRepository {
        private val flow = MutableStateFlow(initial)
        override val persistedLocation: Flow<PersistedQiblaLocation> = flow
        override val state: Flow<QiblaLocationState> = flow.map { it.state }
        override suspend fun savePinnedLocation(point: GeoPoint, label: String?) = Unit
        override suspend fun saveGpsSelection(point: GeoPoint, label: String?) = Unit
        override suspend fun clearManualPin() = Unit
    }

    private class FakeSearchRepository : QiblaLocationSearchRepository {
        override suspend fun search(query: String): List<QiblaSearchResult> = emptyList()
    }

    private class FakeConnectivityObserver(
        initialOnline: Boolean,
    ) : QiblaConnectivityObserver {
        val onlineFlow = MutableStateFlow(initialOnline)
        override fun observeIsOnline(): Flow<Boolean> = onlineFlow
    }

    private class FakeAppLocationSource(
        var result: QiblaAppLocationFix? = null,
    ) : QiblaAppLocationSource {
        override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? = result
    }

    private val cairo = GeoPoint(latitude = 30.0444, longitude = 31.2357)
    private val london = GeoPoint(latitude = 51.5074, longitude = -0.1278)
    private fun utc(iso: String): Long = Instant.parse(iso).toEpochMilli()

    @Test
    fun hasValidatedInternet_requiresBothInternetAndValidatedCapabilities() {
        assertTrue(
            AndroidQiblaConnectivityObserver.hasValidatedInternet(
                hasInternetCapability = true,
                hasValidatedCapability = true,
            ),
        )
        assertFalse(
            AndroidQiblaConnectivityObserver.hasValidatedInternet(
                hasInternetCapability = true,
                hasValidatedCapability = false,
            ),
        )
        assertFalse(
            AndroidQiblaConnectivityObserver.hasValidatedInternet(
                hasInternetCapability = false,
                hasValidatedCapability = true,
            ),
        )
        assertFalse(
            AndroidQiblaConnectivityObserver.hasValidatedInternet(
                hasInternetCapability = false,
                hasValidatedCapability = false,
            ),
        )
    }

    @Test
    fun appLocationHook_populatesUnpinnedLocationAndSensorDeclination() = runBlocking {
        val sensors = FakeSensorSource()
        val appSource = FakeAppLocationSource(
            QiblaAppLocationFix(
                fix = LocationFix(point = cairo, accuracyMeters = 12f, timestampMillis = 1_000L),
                label = "Cairo",
            ),
        )

        val vm = QiblaViewModel(
            sensorSource = sensors,
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { utc("2026-06-21T07:00:00Z") },
            appLocationSource = appSource,
        )

        val state = vm.uiState.value
        assertEquals(cairo, state.locationState.selectedLocation)
        assertEquals(cairo, state.locationState.gpsFix?.point)
        assertEquals("Cairo", state.locationLabel)
        assertFalse(state.locationState.isLocationManuallyPinned)
        assertNotNull(state.qiblaBearingDeg)
        assertEquals(cairo, sensors.lastUpdatedLocation)
    }

    @Test
    fun appLocationHook_neverOverwritesManuallyPinnedLocation() = runBlocking {
        val sensors = FakeSensorSource()
        val pinned = PersistedQiblaLocation(
            state = QiblaLocationState(
                selectedLocation = london,
                isLocationManuallyPinned = true,
            ),
            label = "My Mosque",
        )
        val appSource = FakeAppLocationSource(
            QiblaAppLocationFix(
                fix = LocationFix(point = cairo, accuracyMeters = 8f, timestampMillis = 2_000L),
                label = "Cairo",
            ),
        )

        val vm = QiblaViewModel(
            sensorSource = sensors,
            locationRepository = FakeLocationRepository(pinned),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { utc("2026-06-21T07:00:00Z") },
            appLocationSource = appSource,
        )

        val state = vm.uiState.value
        assertEquals(london, state.locationState.selectedLocation)
        assertEquals("My Mosque", state.locationLabel)
        assertTrue(state.locationState.isLocationManuallyPinned)
        // Blue GPS dot is still recorded so Pan/Pin & Recenter on GPS work,
        // and physical WMM / FOP location tracks actual device GPS (Cairo), not remote pin (London).
        assertEquals(cairo, state.locationState.gpsFix?.point)
        assertTrue(state.canRecenterOnGps)
        assertEquals(cairo, sensors.lastUpdatedLocation)
    }

    @Test
    fun appLocationHook_whenPermissionDenied_leavesEmptyStateCleanly() = runBlocking {
        val sensors = FakeSensorSource()
        val appSource = FakeAppLocationSource(result = null)

        val vm = QiblaViewModel(
            sensorSource = sensors,
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { utc("2026-06-21T07:00:00Z") },
            appLocationSource = appSource,
        )

        val state = vm.uiState.value
        assertFalse(state.hasSelectedLocation)
        assertNull(state.locationState.gpsFix)
        assertNull(state.locationLabel)
        assertNull(sensors.lastUpdatedLocation)
    }

    @Test
    fun collectConnectivity_suggestsOfflineFallbackWithoutHijackingMidSession() = runBlocking {
        val connectivity = FakeConnectivityObserver(initialOnline = true)
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { utc("2026-06-21T07:00:00Z") },
            connectivityObserver = connectivity,
        )
        vm.setLocation(cairo, label = "Cairo")
        vm.selectMethod(QiblaMode.MANUAL_MAP)

        val job = launch(Dispatchers.Unconfined) {
            vm.collectConnectivity()
        }
        try {
            assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
            assertNull(vm.uiState.value.suggestion)

            // Brief drop must be debounced (~1.5s) before showing the offline suggestion.
            connectivity.onlineFlow.value = false
            assertTrue(vm.uiState.value.hasMapTilesOrInternet)
            assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
            assertNull(vm.uiState.value.suggestion)

            delay(QiblaViewModel.CONNECTIVITY_OFFLINE_DEBOUNCE_MS + 150L)
            assertFalse(vm.uiState.value.hasMapTilesOrInternet)
            assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
            assertEquals(QiblaSuggestion.OFFLINE_USE_COMPASS, vm.uiState.value.suggestion)

            // Recovery back online clears the offline suggestion immediately without hijacking.
            connectivity.onlineFlow.value = true
            assertTrue(vm.uiState.value.hasMapTilesOrInternet)
            assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
            assertNull(vm.uiState.value.suggestion)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun collectConnectivity_initialOfflineSunnyStartsOnHonestCompass() = runBlocking {
        val connectivity = FakeConnectivityObserver(initialOnline = false)
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { utc("2026-06-21T07:00:00Z") },
            connectivityObserver = connectivity,
        )
        vm.setLocation(cairo, label = "Cairo")

        val job = launch(Dispatchers.Unconfined) {
            vm.collectConnectivity()
        }
        try {
            assertFalse(vm.uiState.value.hasMapTilesOrInternet)
            assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun refreshShadowGuidancePeriodically_updatesShadowWithoutHijackingMode() = runBlocking {
        var now = utc("2026-06-21T07:00:00Z") // sunny morning in Cairo
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { now },
        )
        vm.setLocation(cairo, label = "Cairo")
        vm.setHasMapTilesOrInternet(false)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)

        val job = launch(Dispatchers.Default) {
            vm.refreshShadowGuidancePeriodically(intervalMillis = 1_000L)
        }
        try {
            now = utc("2026-06-21T22:00:00Z") // night in Cairo
            delay(1_150L)
            assertFalse(vm.uiState.value.isSunUsable)
            assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        } finally {
            job.cancel()
        }
    }
}
