package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.PersistedQiblaLocation
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.LocationProvenance
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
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

class QiblaManualMapViewModelTest {

    private class NoMagSensorSource(hasMag: Boolean = false) : QiblaSensorSource {
        private val caps = DeviceSensorCapabilities(
            hasMagnetometer = hasMag,
            hasUncalibratedMagnetometer = hasMag,
            hasRealGyroscope = true,
            hasRotationVector = hasMag,
            hasGeomagneticRotationVector = hasMag,
            hasAccelerometer = true,
        )
        override fun capabilities(): DeviceSensorCapabilities = caps
        override fun updateLocation(point: GeoPoint?) = Unit
        override fun headingReadings(): Flow<HeadingReading> = emptyFlow()
        override fun magneticHealthReports(): Flow<MagneticHealthReport> = emptyFlow()
        override fun gameRotationAzimuthDegrees(): Flow<Double> = emptyFlow()
    }

    private class RecordingLocationRepo : QiblaLocationRepository {
        private val flow = MutableStateFlow(PersistedQiblaLocation())
        val savedPins = mutableListOf<Pair<GeoPoint, String?>>()
        val savedGps = mutableListOf<Pair<GeoPoint, String?>>()
        var clearCalls = 0
        override val persistedLocation: Flow<PersistedQiblaLocation> = flow
        override val state: Flow<QiblaLocationState> = flow.map { it.state }.distinctUntilChanged()
        override suspend fun savePinnedLocation(point: GeoPoint, label: String?) {
            savedPins += point to label
            flow.value = PersistedQiblaLocation(
                state = QiblaLocationState(selectedLocation = point, isLocationManuallyPinned = true),
                label = label,
            )
        }
        override suspend fun saveGpsSelection(point: GeoPoint, label: String?) {
            savedGps += point to label
        }
        override suspend fun clearManualPin() {
            clearCalls++
        }
    }

    private val origin = GeoPoint(30.0444, 31.2357)
    private val shifted = GeoPoint(30.0500, 31.2400)
    private val eastLandmark = GeoPoint(30.0444, 31.2380) // ~220 m east
    private val northLandmark = GeoPoint(30.0465, 31.2357) // ~233 m north

    private fun createVm(
        hasMagnetometer: Boolean = false,
        repo: RecordingLocationRepo = RecordingLocationRepo(),
    ): QiblaViewModel = QiblaViewModel(
        sensorSource = NoMagSensorSource(hasMag = hasMagnetometer),
        locationRepository = repo,
        searchRepository = object : QiblaLocationSearchRepository {
            override suspend fun search(query: String): List<QiblaSearchResult> = emptyList()
        },
        overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        clockMillis = { 10_000L },
        elapsedMillis = { 10_000L },
    )

    @Test
    fun `device without magnetometer starts directly in Manual Map at Location screen`() {
        val vm = createVm(hasMagnetometer = false)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(ManualMapScreen.LOCATION, vm.uiState.value.manualMapScreen)
        assertEquals(ManualMapStage.EXPLORE, vm.uiState.value.manualMapStage)
        assertFalse(vm.uiState.value.hasConfirmedManualOrigin)
    }

    @Test
    fun `full four-screen flow supports tap, manual clear, flip, face, lock, realign, interruption, and done`() = runBlocking {
        val vm = createVm(hasMagnetometer = true)
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        kotlinx.coroutines.yield()

        vm.setLocation(origin, "Test", isManuallyPinned = true)
        vm.selectMethod(QiblaMode.MANUAL_MAP)
        assertEquals(ManualMapScreen.LOCATION, vm.uiState.value.manualMapScreen)
        assertTrue(vm.uiState.value.isManualMapOpenedFromCompass)

        // Screen 1 -> Screen 2 (Choose)
        vm.enterManualAlignFromCurrentView()
        assertEquals(ManualMapScreen.CHOOSE, vm.uiState.value.manualMapScreen)
        assertEquals(origin, vm.uiState.value.manualMapAlignedOrigin)
        assertTrue(vm.uiState.value.isManualChooseNextAwaitingInteraction)

        // Tap landmark east -> H ~= 90°, camera pending so lock/next blocked until settled
        vm.onManualLandmarkTapped(eastLandmark)
        assertEquals(90.0, vm.uiState.value.manualMapAngleDeg, 0.2)
        assertEquals(ManualAlignmentMode.EXACT_POINT, vm.uiState.value.manualAlignmentMode)
        assertTrue(vm.uiState.value.hasManualAlignmentInteraction)
        assertTrue(vm.uiState.value.isManualLandmarkAlignedToTop)
        assertFalse(vm.uiState.value.isManualCameraSettled)
        assertFalse(vm.uiState.value.isManualChooseNextAwaitingInteraction)

        // Stale command id must NOT settle current command
        val pendingCmd = vm.uiState.value.manualMapPendingCommandId
        vm.onManualMapCameraIdle(origin, 16.0, 90.0, commandId = pendingCmd - 1)
        assertFalse(vm.uiState.value.isManualCameraSettled)

        // Current command id settles
        vm.onManualMapCameraIdle(origin, 16.0, 90.0, commandId = pendingCmd)
        assertTrue(vm.uiState.value.isManualCameraSettled)

        // Manual correction clears exact marker & switches to MANUAL mode without snapping back
        vm.onManualMapDrag(10.0)
        assertEquals(100.0, vm.uiState.value.manualMapAngleDeg, 0.2)
        assertFalse(vm.uiState.value.isManualLandmarkAlignedToTop)
        assertNull(vm.uiState.value.manualLandmarkPoint)
        assertEquals(ManualAlignmentMode.MANUAL, vm.uiState.value.manualAlignmentMode)
        assertTrue(vm.uiState.value.hasManualAlignmentInteraction)

        // Flip 180°
        vm.flipManualMap180()
        assertEquals(280.0, vm.uiState.value.manualMapAngleDeg, 0.2)
        assertTrue(vm.uiState.value.manualDidFlip180)
        val flipCmd = vm.uiState.value.manualMapPendingCommandId
        vm.onManualMapCameraIdle(origin, 16.0, 280.0, commandId = flipCmd)

        // Choose -> Face (skips dialog because interaction is true!)
        vm.onManualChooseNextClicked()
        assertFalse(vm.uiState.value.isManualChooseGuidanceDialogOpen)
        assertEquals(ManualMapScreen.FACE, vm.uiState.value.manualMapScreen)

        // Face -> Qibla (Locked) with zero haptics
        vm.confirmManualStep1()
        assertEquals(ManualMapScreen.QIBLA, vm.uiState.value.manualMapScreen)
        assertEquals(ManualMapStage.LOCKED, vm.uiState.value.manualMapStage)
        assertEquals(2, vm.uiState.value.manualStep)
        assertTrue(haptics.isEmpty())

        // Interruption revokes lock back to Face (idempotent!)
        vm.revokeManualLockOnInterruption()
        assertEquals(ManualMapScreen.FACE, vm.uiState.value.manualMapScreen)
        assertEquals(origin, vm.uiState.value.manualMapAlignedOrigin)
        assertEquals(280.0, vm.uiState.value.manualMapAngleDeg, 0.2)
        vm.revokeManualLockOnInterruption()
        assertEquals(ManualMapScreen.FACE, vm.uiState.value.manualMapScreen)

        // Face -> Lock -> Realign goes directly to Choose preserving H & interaction flag
        vm.confirmManualStep1()
        assertEquals(ManualMapScreen.QIBLA, vm.uiState.value.manualMapScreen)
        vm.returnToManualStep1()
        assertEquals(ManualMapScreen.CHOOSE, vm.uiState.value.manualMapScreen)
        assertEquals(280.0, vm.uiState.value.manualMapAngleDeg, 0.2)
        assertTrue(vm.uiState.value.hasManualAlignmentInteraction)

        // Done returns to Compass (since opened from Compass)
        vm.onManualChooseNextClicked()
        vm.confirmManualStep1()
        vm.finishManualGuide()
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        job.cancel()
    }

    @Test
    fun `pale Next opens guidance dialog and Continue anyway opens Face without setting interaction`() {
        val vm = createVm(hasMagnetometer = false)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.enterManualAlignFromCurrentView()
        assertTrue(vm.uiState.value.isManualChooseNextAwaitingInteraction)

        // Tap pale Next -> dialog opens
        vm.onManualChooseNextClicked()
        assertTrue(vm.uiState.value.isManualChooseGuidanceDialogOpen)
        assertEquals(ManualMapScreen.CHOOSE, vm.uiState.value.manualMapScreen)

        // Dismiss -> stays on Choose unchanged
        vm.dismissManualChooseGuidanceDialog()
        assertFalse(vm.uiState.value.isManualChooseGuidanceDialogOpen)
        assertFalse(vm.uiState.value.hasManualAlignmentInteraction)

        // Reopen -> Continue anyway -> goes to Face leaving interaction false and pin null
        vm.onManualChooseNextClicked()
        vm.continueManualChooseAnyway()
        assertFalse(vm.uiState.value.isManualChooseGuidanceDialogOpen)
        assertEquals(ManualMapScreen.FACE, vm.uiState.value.manualMapScreen)
        assertFalse(vm.uiState.value.hasManualAlignmentInteraction)
        assertNull(vm.uiState.value.manualLandmarkPoint)

        // Back from Face restores pale Next!
        vm.returnFromManualFaceToChoose()
        assertEquals(ManualMapScreen.CHOOSE, vm.uiState.value.manualMapScreen)
        assertTrue(vm.uiState.value.isManualChooseNextAwaitingInteraction)
    }

    @Test
    fun `zero-rotation accepted tap lights Next immediately and rejected tap keeps previous selection`() {
        val vm = createVm(hasMagnetometer = false)
        vm.onGpsFix(LocationFix(origin, accuracyMeters = 20f, provenance = LocationProvenance.LIVE))
        vm.enterManualAlignFromCurrentView()
        assertEquals(0.0, vm.uiState.value.manualMapAngleDeg, 0.1)

        // Straight-ahead tap (~233m north) sets interaction true and settles immediately
        vm.onManualLandmarkTapped(northLandmark)
        assertTrue(vm.uiState.value.hasManualAlignmentInteraction)
        assertEquals(ManualAlignmentMode.EXACT_POINT, vm.uiState.value.manualAlignmentMode)
        assertTrue(vm.uiState.value.isManualCameraSettled)
        assertEquals(northLandmark, vm.uiState.value.manualLandmarkPoint)

        // Rejected tap (within 20m GPS uncertainty) preserves previous selection & marks kept
        val tooClose = GeoPoint(30.04445, 31.2357)
        vm.onManualLandmarkTapped(tooClose)
        assertEquals(ManualLandmarkWarning.REJECTED_UNCERTAINTY, vm.uiState.value.manualLandmarkWarning)
        assertTrue(vm.uiState.value.manualMapRejectedKeptPrevious)
        assertEquals(northLandmark, vm.uiState.value.manualLandmarkPoint)

        // Later GPS fix with tighter accuracy must NOT affect frozen origin uncertainty
        vm.onGpsFix(LocationFix(origin, accuracyMeters = 2f, provenance = LocationProvenance.LIVE))
        vm.onManualLandmarkTapped(tooClose)
        assertEquals(ManualLandmarkWarning.REJECTED_UNCERTAINTY, vm.uiState.value.manualLandmarkWarning)
    }

    @Test
    fun `rapid nudges accumulate across 0 and 360 and keep interaction true when returning to 0`() {
        val vm = createVm(hasMagnetometer = false)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.enterManualAlignFromCurrentView()
        vm.onManualMapDrag(355.0)
        assertEquals(355.0, vm.uiState.value.manualMapAngleDeg, 1e-4)

        // Two rapid right nudges (+5, +5) reach 5°
        vm.onManualMapNudge(5.0)
        vm.onManualMapNudge(5.0)
        assertEquals(5.0, vm.uiState.value.manualMapAngleDeg, 1e-4)
        assertEquals(5.0, vm.uiState.value.manualMapPendingBearingTargetDeg!!, 1e-4)

        // One left nudge returns to 0° and keeps interaction true
        vm.onManualMapNudge(-5.0)
        assertEquals(0.0, vm.uiState.value.manualMapAngleDeg, 1e-4)
        assertTrue(vm.uiState.value.hasManualAlignmentInteraction)
    }

    @Test
    fun `north-up never sets interaction flag and clears broken exact marker`() {
        val vm = createVm(hasMagnetometer = false)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.enterManualAlignFromCurrentView()
        vm.resetManualMapNorth()
        assertFalse(vm.uiState.value.hasManualAlignmentInteraction)

        vm.onManualLandmarkTapped(eastLandmark)
        vm.onManualMapCameraIdle(origin, 16.0, 90.0, vm.uiState.value.manualMapPendingCommandId)
        assertNotNull(vm.uiState.value.manualLandmarkPoint)

        vm.resetManualMapNorth()
        assertNull(vm.uiState.value.manualLandmarkPoint)
        assertFalse(vm.uiState.value.isManualLandmarkAlignedToTop)
    }

    @Test
    fun `reversible Back from Choose to Location preserves alignment and changed origin clears it`() {
        val vm = createVm(hasMagnetometer = false)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.zoomManualMapBy(1.0)
        val userZoom = vm.uiState.value.manualMapZoom
        vm.enterManualAlignFromCurrentView()
        vm.onManualLandmarkTapped(eastLandmark)
        vm.onManualMapCameraIdle(origin, userZoom, 90.0, vm.uiState.value.manualMapPendingCommandId)

        // Back to Location preserves alignment & zoom
        vm.exitManualAlignToExplore()
        assertEquals(ManualMapScreen.LOCATION, vm.uiState.value.manualMapScreen)
        assertEquals(userZoom, vm.uiState.value.manualMapZoom, 1e-6)
        assertTrue(vm.uiState.value.hasManualAlignmentInteraction)
        assertEquals(eastLandmark, vm.uiState.value.manualLandmarkPoint)

        // Re-entering Choose with unchanged origin restores everything
        vm.enterManualAlignFromCurrentView()
        assertEquals(90.0, vm.uiState.value.manualMapAngleDeg, 0.2)
        assertEquals(eastLandmark, vm.uiState.value.manualLandmarkPoint)
        assertTrue(vm.uiState.value.hasManualAlignmentInteraction)

        // Changing origin in draft edit clears stale alignment
        vm.exitManualAlignToExplore()
        vm.startManualDraftEdit()
        vm.onManualMapCameraIdle(shifted, userZoom, 0.0)
        vm.useManualDraftForSession()
        assertFalse(vm.uiState.value.hasManualAlignmentInteraction)
        assertNull(vm.uiState.value.manualLandmarkPoint)
        assertEquals(0.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
    }

    @Test
    fun `handleManualGuideBack closes overlays in priority order and delegates at tab root`() {
        val vm = createVm(hasMagnetometer = false)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.enterManualAlignFromCurrentView()
        vm.onManualChooseNextClicked()
        assertTrue(vm.uiState.value.isManualChooseGuidanceDialogOpen)

        assertTrue(vm.handleManualGuideBack()) // closes dialog
        assertFalse(vm.uiState.value.isManualChooseGuidanceDialogOpen)

        assertTrue(vm.handleManualGuideBack()) // Choose -> Location
        assertEquals(ManualMapScreen.LOCATION, vm.uiState.value.manualMapScreen)

        assertFalse(vm.handleManualGuideBack()) // tab root without magnetometer delegates out
    }

    @Test
    fun `camera-only show my position never writes storage or clears manual pin`() {
        val repo = RecordingLocationRepo()
        val vm = createVm(hasMagnetometer = false, repo = repo)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.onGpsFix(LocationFix(shifted, accuracyMeters = 18f, provenance = LocationProvenance.LIVE))
        val prevToken = vm.uiState.value.manualMapCameraMoveToken

        vm.showMyPositionOnManualMap()

        assertEquals(shifted, vm.uiState.value.manualMapCameraTarget)
        assertTrue(vm.uiState.value.manualMapCameraMoveToken > prevToken)
        assertEquals(origin, vm.uiState.value.locationState.selectedLocation)
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertTrue(repo.savedGps.isEmpty())
        assertTrue(repo.savedPins.isEmpty())
        assertEquals(0, repo.clearCalls)
    }

    @Test
    fun `area zoom initializes once when first location arrives`() {
        val vm = createVm(hasMagnetometer = false)
        assertEquals(QiblaMapConfig.MANUAL_MAP_FALLBACK_ZOOM, vm.uiState.value.manualMapZoom, 1e-6)
        vm.onGpsFix(LocationFix(origin, accuracyMeters = 15f, provenance = LocationProvenance.LIVE))
        assertEquals(QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM, vm.uiState.value.manualMapZoom, 1e-6)

        vm.zoomManualMapBy(1.2)
        val zoomed = vm.uiState.value.manualMapZoom
        vm.onGpsFix(LocationFix(shifted, accuracyMeters = 12f, provenance = LocationProvenance.LIVE))
        assertEquals(zoomed, vm.uiState.value.manualMapZoom, 1e-6)
    }

    @Test
    fun `draft edit cancel, session override without persist, explicit save, and shared override across modes`() {
        val repo = RecordingLocationRepo()
        val vm = createVm(hasMagnetometer = true, repo = repo)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.selectMethod(QiblaMode.MANUAL_MAP)

        vm.startManualDraftEdit()
        vm.onManualMapCameraIdle(shifted, 16.0, 0.0)
        vm.cancelManualDraftEdit()
        assertFalse(vm.uiState.value.isManualDraftEditing)
        assertEquals(origin, vm.uiState.value.effectiveManualOrigin)
        assertTrue(repo.savedPins.isEmpty())

        vm.startManualDraftEdit()
        vm.onManualMapCameraIdle(shifted, 16.0, 0.0)
        vm.useManualDraftForSession()
        assertEquals(shifted, vm.uiState.value.sessionOriginOverride)
        assertEquals(shifted, vm.uiState.value.effectiveManualOrigin)
        assertTrue(repo.savedPins.isEmpty())

        // Unified Location Model: switching to Compass keeps the shared one-time location active!
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(shifted, vm.uiState.value.sessionOriginOverride)
        assertEquals(shifted, vm.uiState.value.activeLocationPoint)
        assertEquals(origin, vm.uiState.value.locationState.selectedLocation)

        vm.selectMethod(QiblaMode.MANUAL_MAP)
        vm.startManualDraftEdit()
        vm.onManualMapCameraIdle(shifted, 16.0, 0.0)
        vm.saveManualDraftAsPin()
        assertEquals(1, repo.savedPins.size)
        assertEquals(shifted, repo.savedPins.single().first)
        assertEquals(shifted, vm.uiState.value.locationState.selectedLocation)
        assertNull(vm.uiState.value.sessionOriginOverride)
    }

    @Test
    fun `late GPS update never moves frozen origin or locked result`() {
        val vm = createVm(hasMagnetometer = false)
        vm.onGpsFix(LocationFix(origin, accuracyMeters = 20f, provenance = LocationProvenance.LIVE))
        vm.enterManualAlignFromCurrentView()
        vm.onManualMapDrag(45.0)
        vm.onManualChooseNextClicked()
        vm.confirmManualStep1()
        val lockedBearing = vm.uiState.value.qiblaBearingDeg

        vm.onGpsFix(LocationFix(shifted, accuracyMeters = 10f, provenance = LocationProvenance.LIVE))

        assertEquals(origin, vm.uiState.value.manualMapAlignedOrigin)
        assertEquals(ManualMapStage.LOCKED, vm.uiState.value.manualMapStage)
        assertEquals(45.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(lockedBearing, vm.uiState.value.qiblaBearingDeg)
    }

    @Test
    fun `map load failure, timeout, and retry preserve camera and draft`() {
        val vm = createVm(hasMagnetometer = false)
        vm.setLocation(origin, isManuallyPinned = true)
        vm.startManualDraftEdit()
        vm.onManualMapCameraIdle(shifted, 16.5, 0.0)

        vm.onManualMapLoadTimedOut()
        assertEquals(ManualMapLoadState.INCOMPLETE_TIMEOUT, vm.uiState.value.manualMapLoadState)

        vm.onManualMapLoadFailed()
        assertEquals(ManualMapLoadState.FAILED, vm.uiState.value.manualMapLoadState)

        val prevRetryToken = vm.uiState.value.manualMapRetryToken
        vm.retryManualMapLoad()
        assertEquals(ManualMapLoadState.LOADING, vm.uiState.value.manualMapLoadState)
        assertTrue(vm.uiState.value.manualMapRetryToken > prevRetryToken)
        assertEquals(shifted, vm.uiState.value.manualDraftLocation)
        assertEquals(16.5, vm.uiState.value.manualMapZoom, 1e-6)

        vm.onManualMapLoadSucceeded()
        assertEquals(ManualMapLoadState.LOADED, vm.uiState.value.manualMapLoadState)
        assertNotNull(vm.uiState.value.manualDraftLocation)
    }
}
