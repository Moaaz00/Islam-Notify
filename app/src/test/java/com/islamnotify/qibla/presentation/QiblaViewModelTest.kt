package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.PersistedQiblaLocation
import com.islamnotify.qibla.data.location.QiblaAppLocationFix
import com.islamnotify.qibla.data.location.QiblaAppLocationSource
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingProviderType
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaViewModelTest {

    private class FakeSensorSource(
        private val caps: DeviceSensorCapabilities = DeviceSensorCapabilities(
            hasMagnetometer = true,
            hasUncalibratedMagnetometer = true,
            hasRealGyroscope = true,
            hasRotationVector = true,
            hasGeomagneticRotationVector = true,
            hasAccelerometer = true,
        ),
        val headings: Flow<HeadingReading> = emptyFlow(),
        val healths: Flow<MagneticHealthReport> = emptyFlow(),
    ) : QiblaSensorSource {
        var lastUpdatedPoint: GeoPoint? = null
        var updateLocationCalls: Int = 0

        override fun capabilities(): DeviceSensorCapabilities = caps

        override fun updateLocation(point: GeoPoint?) {
            updateLocationCalls++
            lastUpdatedPoint = point
        }

        override fun headingReadings(): Flow<HeadingReading> = headings
        override fun magneticHealthReports(): Flow<MagneticHealthReport> = healths
    }

    private class FakeLocationRepository(
        initial: PersistedQiblaLocation = PersistedQiblaLocation(),
    ) : QiblaLocationRepository {
        private val flow = MutableStateFlow(initial)
        val savedPins = mutableListOf<Pair<GeoPoint, String?>>()
        val savedGps = mutableListOf<Pair<GeoPoint, String?>>()
        var clearManualPinCalls: Int = 0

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
            flow.value = PersistedQiblaLocation(
                state = QiblaLocationState(selectedLocation = point, isLocationManuallyPinned = false),
                label = label,
            )
        }

        override suspend fun clearManualPin() {
            clearManualPinCalls++
            val current = flow.value
            flow.value = current.copy(
                state = current.state.copy(isLocationManuallyPinned = false),
            )
        }
    }

    private class FakeSearchRepository(
        private val handler: suspend (String) -> List<QiblaSearchResult> = { emptyList() },
        private val reverseHandler: suspend (GeoPoint) -> String? = { null },
    ) : QiblaLocationSearchRepository {
        val recordedQueries = mutableListOf<String>()
        val recordedBiasPoints = mutableListOf<GeoPoint?>()
        val recordedReversePoints = mutableListOf<GeoPoint>()

        override suspend fun search(query: String): List<QiblaSearchResult> {
            recordedQueries += query
            return handler(query)
        }

        override suspend fun search(query: String, biasPoint: GeoPoint?): List<QiblaSearchResult> {
            recordedBiasPoints += biasPoint
            return search(query)
        }

        override suspend fun reverseGeocode(point: GeoPoint): String? {
            recordedReversePoints += point
            return reverseHandler(point)
        }
    }

    private fun createVm(
        sensorSource: QiblaSensorSource = FakeSensorSource(),
        locationRepository: QiblaLocationRepository = FakeLocationRepository(),
        searchRepository: QiblaLocationSearchRepository = FakeSearchRepository(),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        clockMillis: () -> Long = { Instant.parse("2026-06-21T07:00:00Z").toEpochMilli() },
    ): QiblaViewModel = QiblaViewModel(sensorSource, locationRepository, searchRepository, scope, clockMillis)

    private val cairo = GeoPoint(latitude = 30.0444, longitude = 31.2357)
    private val alexandria = GeoPoint(latitude = 31.2001, longitude = 29.9187)
    private val giza = GeoPoint(latitude = 30.0131, longitude = 31.2089)

    private fun heading(deg: Double, tilted: Boolean = false): HeadingReading = HeadingReading(
        trueNorthHeadingDeg = deg,
        conservativeErrorDeg = null,
        provider = HeadingProviderType.ROTATION_VECTOR,
        isTrueNorthCorrected = true,
        pitchDeg = 0.0,
        rollDeg = 0.0,
        isTooTilted = tilted,
        timestampNanos = 1L,
    )

    private fun healthReport(health: MagneticHealth): MagneticHealthReport = MagneticHealthReport(
        health = health,
        measuredMicroTesla = if (health == MagneticHealth.JAMMED) 95.0 else 43.0,
        expectedMicroTesla = 43.0,
        inclinationErrorDeg = if (health == MagneticHealth.JAMMED) 25.0 else 0.0,
        fieldVarianceMicroTesla = if (health == MagneticHealth.JAMMED) 8.0 else 0.5,
        gyroMagMismatchDeg = null,
        reasons = if (health == MagneticHealth.JAMMED) listOf("High field") else emptyList(),
    )

    private fun driveHeadingUntilSettled(vm: QiblaViewModel, targetDeg: Double, steps: Int = 60) {
        if (vm.uiState.value.mode == QiblaMode.HONEST_COMPASS &&
            vm.uiState.value.compassFieldHealth != MagneticHealth.CLEAN
        ) {
            repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
                vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
            }
        }
        repeat(steps) { vm.onHeadingReading(heading(targetDeg)) }
    }

    @Test
    fun `missing magnetometer starts on MANUAL_MAP and blocks Compass`() {
        val noMagSource = FakeSensorSource(
            caps = DeviceSensorCapabilities(
                hasMagnetometer = false,
                hasUncalibratedMagnetometer = false,
                hasRealGyroscope = false,
                hasRotationVector = false,
                hasGeomagneticRotationVector = false,
                hasAccelerometer = true,
            ),
        )
        val vm = createVm(noMagSource)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.hasMagnetometer)

        val options = vm.uiState.value.methodOptions().associateBy { it.mode }
        assertEquals(setOf(QiblaMode.HONEST_COMPASS, QiblaMode.MANUAL_MAP), options.keys)
        assertFalse(options.getValue(QiblaMode.HONEST_COMPASS).enabled)
        assertEquals(QiblaMethodBadge.NO_COMPASS_SENSOR, options.getValue(QiblaMode.HONEST_COMPASS).badge)
        assertTrue(options.getValue(QiblaMode.MANUAL_MAP).enabled)
        assertEquals(QiblaMethodBadge.RECOMMENDED_NOW, options.getValue(QiblaMode.MANUAL_MAP).badge)
        assertTrue(options.getValue(QiblaMode.MANUAL_MAP).isHighlighted)

        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
    }

    @Test
    fun `alignment hysteresis enters at 8 deg, holds at 10 deg, exits above 12 deg`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        val qibla = (vm.uiState.value.bearingResult as QiblaBearingResult.Bearing).degreesFromTrueNorth

        vm.onHeadingReading(heading(qibla + 30.0))
        assertFalse(vm.uiState.value.isAligned)

        driveHeadingUntilSettled(vm, qibla + 9.0)
        assertFalse(vm.uiState.value.isAligned)

        driveHeadingUntilSettled(vm, qibla + 7.5)
        assertTrue(vm.uiState.value.isAligned)

        driveHeadingUntilSettled(vm, qibla + 10.0)
        assertTrue(vm.uiState.value.isAligned)

        driveHeadingUntilSettled(vm, qibla + 13.0)
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `haptic fires exactly once on false to true alignment transition`() = runBlocking {
        var nowMs = 1_000L
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = object : QiblaLocationSearchRepository {
                override suspend fun search(query: String): List<QiblaSearchResult> = emptyList()
            },
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            elapsedMillis = { nowMs },
        )
        val haptics = mutableListOf<Unit>()
        val collectorJob = launch {
            vm.hapticEvents.collect { haptics.add(it) }
        }
        kotlinx.coroutines.yield()

        vm.setLocation(cairo, "Cairo")
        val qibla = (vm.uiState.value.bearingResult as QiblaBearingResult.Bearing).degreesFromTrueNorth

        vm.onHeadingReading(heading(qibla + 45.0))
        assertEquals(0, haptics.size)

        driveHeadingUntilSettled(vm, qibla + 5.0)
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)

        repeat(10) { vm.onHeadingReading(heading(qibla + 2.0)) }
        driveHeadingUntilSettled(vm, qibla + 10.0)
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)

        nowMs += QiblaViewModel.ALIGNMENT_HAPTIC_COOLDOWN_MS + 500L
        driveHeadingUntilSettled(vm, qibla + 20.0)
        assertFalse(vm.uiState.value.isAligned)
        driveHeadingUntilSettled(vm, qibla + 4.0)
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(2, haptics.size)

        collectorJob.cancel()
    }

    @Test
    fun `honest manual flow allows drag in step 1, locks step 2, and keeps gyro guide disabled`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")

        vm.enterManualAlign()
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(ManualMapScreen.LOCATION, vm.uiState.value.manualMapScreen)
        assertFalse(vm.uiState.value.isManualGuideActive)

        vm.enterManualAlignFromCurrentView()
        assertEquals(ManualMapScreen.CHOOSE, vm.uiState.value.manualMapScreen)

        vm.onManualMapDrag(42.5)
        assertEquals(42.5, vm.uiState.value.manualMapAngleDeg, 1e-6)

        vm.onHeadingReading(heading(210.0))
        assertEquals(42.5, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(42.5, vm.uiState.value.activeHeadingDeg, 1e-6)

        vm.toggleManualGyroGuide()
        assertFalse(vm.uiState.value.isManualGuideActive)

        vm.onManualChooseNextClicked()
        assertEquals(ManualMapScreen.FACE, vm.uiState.value.manualMapScreen)

        vm.confirmManualStep1()
        assertEquals(2, vm.uiState.value.manualStep)
        assertEquals(ManualMapStage.LOCKED, vm.uiState.value.manualMapStage)
        assertFalse(vm.uiState.value.isManualGuideActive)

        vm.onManualMapDrag(35.0)
        assertEquals(42.5, vm.uiState.value.manualMapAngleDeg, 1e-6)

        // Gyro guide is permanently removed in Trial 2B
        vm.toggleManualGyroGuide()
        assertFalse(vm.uiState.value.isManualGuideActive)
        vm.onGameRotationAzimuth(130.0)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(42.5, vm.uiState.value.activeHeadingDeg, 1e-6)
    }

    @Test
    fun `no gyroscope and no location safely keep manual guide inactive and block empty lock`() {
        val noGyroSource = FakeSensorSource(
            caps = DeviceSensorCapabilities(
                hasMagnetometer = true,
                hasUncalibratedMagnetometer = false,
                hasRealGyroscope = false,
                hasRotationVector = true,
                hasGeomagneticRotationVector = true,
                hasAccelerometer = true,
            ),
        )
        val vm = createVm(noGyroSource)
        assertFalse(vm.uiState.value.hasRealGyroscope)

        vm.enterManualAlign()
        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()

        // Without a valid bearing/origin, lock must NOT succeed
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)
    }

    @Test
    fun `help sheet and method picker open and close cleanly`() {
        val vm = createVm(FakeSensorSource())
        assertFalse(vm.uiState.value.isHelpSheetOpen)
        assertFalse(vm.uiState.value.isMethodPickerOpen)

        vm.openHelp()
        assertTrue(vm.uiState.value.isHelpSheetOpen)
        vm.closeHelp()
        assertFalse(vm.uiState.value.isHelpSheetOpen)

        vm.openMethodPicker()
        assertTrue(vm.uiState.value.isMethodPickerOpen)
        vm.closeMethodPicker()
        assertFalse(vm.uiState.value.isMethodPickerOpen)
    }

    @Test
    fun `sustained magnetic interference in Compass never hijacks mode and clears after recovery`() = runBlocking {
        var now = 10_000L
        val vm = createVm(clockMillis = { now })
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        kotlinx.coroutines.yield()

        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!
        driveHeadingUntilSettled(vm, qibla)
        yieldOnce()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)

        // Escalation to JAMMED keeps mode on HONEST_COMPASS, widens cone, and suggests Use Map
        vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.basicCompassHealth)
        assertTrue(vm.uiState.value.confidenceConeHalfAngleDeg >= QiblaFallbackMath.JAMMED_CONE_HALF_ANGLE_DEG)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(TurnCueKind.COMPASS_JAMMED, resolveTurnCue(vm.uiState.value))
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

        // Sustained JAMMED updates dwell state machine as well (stream at realistic 200ms cadence)
        repeat(10) {
            now += 200L
            vm.onHeadingReading(heading(qibla))
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.magneticHealth)

        // Recovery to CLEAN holds dwell before clearing suggestion and restoring steady cone
        repeat(15) {
            now += 200L
            vm.onHeadingReading(heading(qibla))
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }

        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(MagneticHealth.CLEAN, vm.uiState.value.basicCompassHealth)
        assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, vm.uiState.value.confidenceConeHalfAngleDeg, 0.1f)
        assertNull(vm.uiState.value.suggestion)
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(TurnCueKind.ALIGNED, resolveTurnCue(vm.uiState.value))

        job.cancel()
    }

    @Test
    fun `1-second periodic CLEAN and JAMMED oscillation produces zero dwell state changes`() {
        var now = 10_000L
        val vm = createVm(clockMillis = { now })
        vm.setLocation(cairo, "Cairo")
        // Establish initial CLEAN baseline before starting oscillation test.
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        var transitions = 0
        var lastHealth = vm.uiState.value.magneticHealth

        // 5 full cycles (10 seconds total) of 1s CLEAN / 1s JAMMED -> ZERO dwell transitions!
        repeat(5) {
            repeat(5) {
                now += 200L
                vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
                if (vm.uiState.value.magneticHealth != lastHealth) {
                    transitions++
                    lastHealth = vm.uiState.value.magneticHealth
                }
            }
            repeat(5) {
                now += 200L
                vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
                if (vm.uiState.value.magneticHealth != lastHealth) {
                    transitions++
                    lastHealth = vm.uiState.value.magneticHealth
                }
            }
        }
        assertEquals(0, transitions)
        assertEquals(MagneticHealth.CLEAN, vm.uiState.value.magneticHealth)

        // Now sustain JAMMED for >1.5s at realistic cadence to transition cleanly once
        repeat(10) {
            now += 200L
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.magneticHealth)
        lastHealth = MagneticHealth.JAMMED

        // Another 5 full cycles of 1s CLEAN / 1s JAMMED while JAMMED -> ZERO dwell transitions!
        repeat(5) {
            repeat(5) {
                now += 200L
                vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
                if (vm.uiState.value.magneticHealth != lastHealth) {
                    transitions++
                    lastHealth = vm.uiState.value.magneticHealth
                }
            }
            repeat(5) {
                now += 200L
                vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
                if (vm.uiState.value.magneticHealth != lastHealth) {
                    transitions++
                    lastHealth = vm.uiState.value.magneticHealth
                }
            }
        }
        assertEquals(0, transitions)
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.magneticHealth)
    }

    @Test
    fun `sustained jammed triggers suggestion on HONEST_COMPASS`() {
        var now = 10_000L
        val vm = createVm(clockMillis = { now })
        vm.setLocation(cairo, "Cairo")

        vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

        repeat(10) {
            now += 200L
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.magneticHealth)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)
    }

    @Test
    fun `user can always switch between Compass and Use Map even while JAMMED`() {
        var now = 10_000L
        val vm = createVm(clockMillis = { now })
        vm.setLocation(cairo, "Cairo")
        repeat(QiblaViewModel.SUSTAINED_JAMMED_SAMPLE_COUNT) {
            now += 150L
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

        vm.selectMethod(QiblaMode.MANUAL_MAP)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)

        val options = vm.uiState.value.methodOptions().associateBy { it.mode }
        assertEquals(setOf(QiblaMode.HONEST_COMPASS, QiblaMode.MANUAL_MAP), options.keys)
        assertTrue(options.getValue(QiblaMode.HONEST_COMPASS).enabled)
        assertEquals(QiblaMethodBadge.METAL_NEARBY, options.getValue(QiblaMode.HONEST_COMPASS).badge)
        assertEquals(QiblaMethodBadge.RECOMMENDED_NOW, options.getValue(QiblaMode.MANUAL_MAP).badge)
        assertTrue(options.getValue(QiblaMode.MANUAL_MAP).isHighlighted)

        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        vm.onHeadingReading(heading(vm.uiState.value.qiblaBearingDeg!!))
        assertTrue(vm.uiState.value.confidenceConeHalfAngleDeg >= QiblaFallbackMath.JAMMED_CONE_HALF_ANGLE_DEG)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)
    }

    @Test
    fun `dismissing a suggestion hides it until a distinct issue triggers or issue clears`() {
        var now = Instant.parse("2026-06-21T07:00:00Z").toEpochMilli()
        val vm = createVm(clockMillis = { now })
        vm.setLocation(cairo, "Cairo")

        // Offline on Use Map triggers OFFLINE_USE_COMPASS
        vm.selectMethod(QiblaMode.MANUAL_MAP)
        vm.setHasMapTilesOrInternet(false)
        assertEquals(QiblaSuggestion.OFFLINE_USE_COMPASS, vm.uiState.value.suggestion)

        // Dismissing hides it even if connectivity stays offline
        vm.dismissSuggestion()
        assertNull(vm.uiState.value.suggestion)
        vm.setHasMapTilesOrInternet(false)
        assertNull(vm.uiState.value.suggestion)

        // Switching online to Compass with sustained JAMMED shows SWITCH_TO_MANUAL_MAP
        vm.setHasMapTilesOrInternet(true)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        repeat(QiblaViewModel.SUSTAINED_JAMMED_SAMPLE_COUNT) {
            now += 150L
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

        // Returning to Use Map and going offline again re-surfaces OFFLINE_USE_COMPASS
        vm.selectMethod(QiblaMode.MANUAL_MAP)
        vm.setHasMapTilesOrInternet(false)
        assertEquals(QiblaSuggestion.OFFLINE_USE_COMPASS, vm.uiState.value.suggestion)
    }

    @Test
    fun `offline interference on Compass suppresses map suggestion while keeping wide cone`() {
        var now = 10_000L
        val vm = createVm(clockMillis = { now })
        vm.setLocation(cairo, "Cairo")
        vm.setHasMapTilesOrInternet(false)
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            now += 150L
            vm.onHeadingReading(heading(vm.uiState.value.qiblaBearingDeg!!))
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.basicCompassHealth)
        assertTrue(vm.uiState.value.confidenceConeHalfAngleDeg >= QiblaFallbackMath.JAMMED_CONE_HALF_ANGLE_DEG)
        assertNull(vm.uiState.value.suggestion)
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `tilted phone suppresses alignment and selectMethod resets manual step and gyro guide`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        val qibla = (vm.uiState.value.bearingResult as QiblaBearingResult.Bearing).degreesFromTrueNorth

        driveHeadingUntilSettled(vm, qibla)
        assertTrue(vm.uiState.value.isAligned)

        vm.onHeadingReading(heading(qibla, tilted = true))
        assertTrue(vm.uiState.value.isTooTilted)
        assertFalse(vm.uiState.value.isAligned)

        vm.enterManualAlign()
        vm.enterManualAlignFromCurrentView()
        vm.onManualMapDrag(30.0)
        vm.onManualChooseNextClicked()
        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()
        assertFalse(vm.uiState.value.isManualGuideActive)
        assertEquals(ManualMapStage.LOCKED, vm.uiState.value.manualMapStage)

        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)
        assertEquals(ManualMapStage.EXPLORE, vm.uiState.value.manualMapStage)
        assertFalse(vm.uiState.value.isManualGuideActive)

        // Re-entering manual mode resets cleanly to North-up explore
        vm.enterManualAlign()
        assertEquals(0.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(ManualMapStage.EXPLORE, vm.uiState.value.manualMapStage)
    }

    @Test
    fun `caution health stays in Compass with amber cone, suggests Use Map, and re-arms cleanly`() {
        var now = 10_000L
        val vm = createVm(clockMillis = { now })
        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!
        driveHeadingUntilSettled(vm, qibla)
        assertTrue(vm.uiState.value.isAligned)

        val caution = MagneticHealthReport(
            health = MagneticHealth.CAUTION,
            measuredMicroTesla = 35.0,
            expectedMicroTesla = 43.0,
            inclinationErrorDeg = 12.0,
            fieldVarianceMicroTesla = 2.0,
            gyroMagMismatchDeg = null,
            reasons = listOf("Field deviation"),
        )
        repeat(30) {
            now += 100L
            vm.onHeadingReading(heading(qibla))
            vm.onMagneticHealthReport(caution)
        }
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(MagneticHealth.CAUTION, vm.uiState.value.magneticHealth)
        assertEquals(QiblaFallbackMath.CAUTION_CONE_HALF_ANGLE_DEG, vm.uiState.value.confidenceConeHalfAngleDeg, 0.1f)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(TurnCueKind.COMPASS_CAUTION, resolveTurnCue(vm.uiState.value))
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

        val cautionOptions = vm.uiState.value.methodOptions().associateBy { it.mode }
        assertEquals(QiblaMethodBadge.RECOMMENDED_NOW, cautionOptions.getValue(QiblaMode.MANUAL_MAP).badge)
        assertTrue(cautionOptions.getValue(QiblaMode.MANUAL_MAP).isHighlighted)

        // Dismissing in CAUTION stays dismissed while remaining in CAUTION
        vm.dismissSuggestion()
        assertNull(vm.uiState.value.suggestion)
        now += 1_000L
        vm.onMagneticHealthReport(caution)
        assertNull(vm.uiState.value.suggestion)

        // Escalating CAUTION -> JAMMED re-arms the stronger red suggestion
        repeat(22) {
            now += 200L
            vm.onHeadingReading(heading(qibla))
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.magneticHealth)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

        // Dismissing and stepping away to CLEAN clears dismissed state so future CAUTION re-surfaces
        vm.dismissSuggestion()
        assertNull(vm.uiState.value.suggestion)
        repeat(28) {
            now += 200L
            vm.onHeadingReading(heading(qibla))
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        assertEquals(MagneticHealth.CLEAN, vm.uiState.value.magneticHealth)
        assertNull(vm.uiState.value.suggestion)

        repeat(22) {
            now += 200L
            vm.onHeadingReading(heading(qibla))
            vm.onMagneticHealthReport(caution)
        }
        assertEquals(MagneticHealth.CAUTION, vm.uiState.value.magneticHealth)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)
    }

    @Test
    fun `tilt hysteresis uses 58 enter and 48 exit when pitch or roll are present`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        fun readingWithPitch(pitch: Double) = HeadingReading(
            trueNorthHeadingDeg = 120.0,
            conservativeErrorDeg = null,
            provider = HeadingProviderType.GEOMAGNETIC_ROTATION_VECTOR,
            isTrueNorthCorrected = true,
            pitchDeg = pitch,
            rollDeg = 0.0,
            isTooTilted = false,
            timestampNanos = 1L,
        )

        vm.onHeadingReading(readingWithPitch(56.0).copy(isTooTilted = false))
        assertFalse(vm.uiState.value.isTooTilted)
        vm.onHeadingReading(readingWithPitch(59.0).copy(isTooTilted = true))
        assertTrue(vm.uiState.value.isTooTilted)
        vm.onHeadingReading(readingWithPitch(50.0).copy(isTooTilted = true))
        assertTrue(vm.uiState.value.isTooTilted)
        vm.onHeadingReading(readingWithPitch(47.0).copy(isTooTilted = false))
        assertFalse(vm.uiState.value.isTooTilted)
    }

    @Test
    fun `collectSensors ingests flows and stops cleanly when cancelled`() = runBlocking {
        val headingFlow = MutableSharedFlow<HeadingReading>(extraBufferCapacity = 2)
        val vm = createVm(FakeSensorSource(headings = headingFlow))
        vm.setLocation(cairo, "Cairo")

        val job = launch { vm.collectSensors() }
        withTimeout(1_000L) {
            headingFlow.subscriptionCount.first { it > 0 }
        }

        headingFlow.tryEmit(heading(120.0))
        withTimeout(1_000L) {
            vm.uiState.first { it.headingDeg == 120.0 }
        }
        assertEquals(120.0, vm.uiState.value.headingDeg, 1e-6)

        job.cancel()
    }

    @Test
    fun `cairo sign math and manual clockwise drag stay end-to-end consistent`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!
        assertEquals(136.1, qibla, 0.5)

        driveHeadingUntilSettled(vm, 100.0, steps = 80)
        assertEquals(100.0, vm.uiState.value.activeHeadingDeg, 0.1)
        assertEquals(qibla - 100.0, vm.uiState.value.relativeArrowDeg!!, 0.15)
        assertTrue(vm.uiState.value.relativeArrowDeg!! > 0.0)

        driveHeadingUntilSettled(vm, 170.0, steps = 80)
        assertEquals(qibla - 170.0, vm.uiState.value.relativeArrowDeg!!, 0.15)
        assertTrue(vm.uiState.value.relativeArrowDeg!! < 0.0)

        vm.enterManualAlign()
        vm.onManualMapDrag(-vm.uiState.value.manualMapAngleDeg)
        assertEquals(0.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        val initialArrow = vm.uiState.value.relativeArrowDeg!!
        assertEquals(qibla, initialArrow, 0.1)

        vm.onManualMapDrag(-90.0)
        assertEquals(270.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(270.0, vm.uiState.value.activeHeadingDeg, 1e-6)
        val expectedArrow = com.islamnotify.qibla.domain.math.AngleMath
            .normalizeSignedDegrees(initialArrow + 90.0)
        assertEquals(expectedArrow, vm.uiState.value.relativeArrowDeg!!, 1e-6)
    }

    @Test
    fun `manual map ignores game rotation azimuth updates after locking`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        vm.enterManualAlign()
        vm.onManualMapDrag(45.0)
        val lockedAngle = vm.uiState.value.manualMapAngleDeg
        assertEquals(45.0, lockedAngle, 1e-6)

        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()
        assertFalse(vm.uiState.value.isManualGuideActive)
        vm.onGameRotationAzimuth(210.0)
        assertEquals(45.0, vm.uiState.value.activeHeadingDeg, 1e-6)
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `setLocation updates bearing and sensor without spurious haptic buzz`() = runBlocking {
        val london = GeoPoint(latitude = 51.5074, longitude = -0.1278)
        val source = FakeSensorSource()
        val vm = createVm(source)
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        kotlinx.coroutines.yield()

        vm.setLocation(cairo, "Cairo")
        assertEquals(cairo, source.lastUpdatedPoint)
        val londonBearing = com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(london)
            as QiblaBearingResult.Bearing

        driveHeadingUntilSettled(vm, londonBearing.degreesFromTrueNorth, steps = 80)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(0, haptics.size)

        vm.setLocation(london, "London")
        kotlinx.coroutines.yield()
        assertEquals(london, source.lastUpdatedPoint)
        assertEquals(londonBearing.degreesFromTrueNorth, vm.uiState.value.qiblaBearingDeg!!, 1e-6)
        assertFalse("Compass clears stale Cairo readings until London readings arrive", vm.uiState.value.isAligned)
        assertEquals(0, haptics.size)

        job.cancel()
    }

    // ------------------------------------------------------------------ Stage 5 tests

    @Test
    fun `entering and canceling pan pin preserves previous location and mode`() {
        val locationRepo = FakeLocationRepository()
        val vm = createVm(locationRepository = locationRepo)
        vm.setLocation(cairo, "Cairo")
        val initialBearing = vm.uiState.value.qiblaBearingDeg

        vm.enterManualAlign()
        vm.onManualMapDrag(33.0)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)

        vm.openPanPin()
        assertEquals(QiblaMode.PAN_PIN, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.isPanPinOpen)
        assertEquals(0.0, vm.uiState.value.activeHeadingDeg, 1e-6)

        vm.onPanPinCameraTargetChanged(alexandria)
        vm.cancelPanPin()

        assertFalse(vm.uiState.value.isPanPinOpen)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(33.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(cairo, vm.uiState.value.locationState.selectedLocation)
        assertEquals("Cairo", vm.uiState.value.locationLabel)
        assertEquals(initialBearing, vm.uiState.value.qiblaBearingDeg)
        assertTrue(locationRepo.savedPins.isEmpty())
    }

    @Test
    fun `confirming pinned location persists, recomputes bearing, and ignores drifted gps`() {
        val source = FakeSensorSource()
        val locationRepo = FakeLocationRepository()
        val vm = createVm(sensorSource = source, locationRepository = locationRepo)
        vm.setLocation(cairo, "Cairo")
        val cairoBearing = vm.uiState.value.qiblaBearingDeg!!

        vm.openPanPin()
        vm.onPanPinCameraTargetChanged(alexandria)
        vm.togglePanPinPinned()
        vm.confirmPinnedLocation()

        assertFalse(vm.uiState.value.isPanPinOpen)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)
        assertEquals(cairo, source.lastUpdatedPoint)
        assertEquals(1, locationRepo.savedPins.size)
        assertEquals(alexandria, locationRepo.savedPins.first().first)

        val alexBearing = vm.uiState.value.qiblaBearingDeg!!
        val expectedAlexBearing = (
            com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(alexandria)
                as QiblaBearingResult.Bearing
            ).degreesFromTrueNorth
        assertEquals(expectedAlexBearing, alexBearing, 1e-6)
        assertTrue("Bearing should differ from Cairo", kotlin.math.abs(alexBearing - cairoBearing) > 0.1)

        val driftedFix = LocationFix(point = giza, accuracyMeters = 80f)
        vm.onGpsFix(driftedFix)
        assertEquals(driftedFix, vm.uiState.value.locationState.gpsFix)
        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)
        assertEquals(alexBearing, vm.uiState.value.qiblaBearingDeg!!, 1e-6)
        assertTrue(vm.uiState.value.canRecenterOnGps)
    }

    @Test
    fun `recenter on gps clears manual pin and snaps back to gps fix`() {
        val source = FakeSensorSource()
        val locationRepo = FakeLocationRepository()
        val vm = createVm(sensorSource = source, locationRepository = locationRepo)

        val gpsFix = LocationFix(point = giza, accuracyMeters = 12f)
        vm.onGpsFix(gpsFix)
        vm.openPanPin()
        vm.onPanPinCameraTargetChanged(alexandria)
        vm.togglePanPinPinned()
        vm.confirmPinnedLocation()
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)

        vm.recenterOnGps()
        assertFalse(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(giza, vm.uiState.value.locationState.selectedLocation)
        assertEquals(giza, source.lastUpdatedPoint)
        assertEquals(2, locationRepo.savedGps.size)
        assertEquals(giza to null, locationRepo.savedGps.last())
        assertFalse(vm.uiState.value.canRecenterOnGps)
    }

    @Test
    fun `search on submit does not fire per keystroke and selection stays in pan pin until confirm`() {
        val alexResult = QiblaSearchResult(
            name = "Alexandria",
            region = "Egypt",
            point = alexandria,
            isOfflineFallback = true,
        )
        val searchRepo = FakeSearchRepository(handler = { listOf(alexResult) })
        val locationRepo = FakeLocationRepository()
        val vm = createVm(locationRepository = locationRepo, searchRepository = searchRepo)
        vm.setLocation(cairo, "Cairo")

        vm.openPanPin()
        vm.onSearchQueryChanged("A")
        vm.onSearchQueryChanged("Al")
        vm.onSearchQueryChanged("Alex")
        assertTrue("Search must NOT fire per keystroke", searchRepo.recordedQueries.isEmpty())

        vm.submitSearch()
        assertEquals(listOf("Alex"), searchRepo.recordedQueries)
        assertEquals(listOf(alexResult), vm.uiState.value.searchResults)
        assertTrue(vm.uiState.value.isSearchOfflineFallback)

        val tokenBeforeSelect = vm.uiState.value.panPinCameraMoveToken
        vm.onSearchResultSelected(alexResult)

        assertEquals(QiblaMode.PAN_PIN, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.isPanPinOpen)
        assertEquals(alexandria, vm.uiState.value.pendingPinLocation)
        assertEquals("Alexandria", vm.uiState.value.pendingPinLabel)
        assertEquals("Search bar keeps user's typed query", "Alex", vm.uiState.value.searchQuery)
        assertTrue(vm.uiState.value.panPinCameraMoveToken > tokenBeforeSelect)
        assertTrue(vm.uiState.value.searchResults.isEmpty())
        assertTrue(locationRepo.savedPins.isEmpty())

        val rooftop = GeoPoint(alexandria.latitude + 0.0005, alexandria.longitude + 0.0004)
        vm.onPanPinCameraTargetChanged(rooftop)
        assertEquals("Alexandria", vm.uiState.value.pendingPinLabel)
        vm.togglePanPinPinned()
        vm.confirmPinnedLocation()

        assertFalse(vm.uiState.value.isPanPinOpen)
        assertEquals(rooftop, vm.uiState.value.locationState.selectedLocation)
        assertEquals("Alexandria", vm.uiState.value.locationLabel)
        assertEquals(rooftop to "Alexandria", locationRepo.savedPins.single())
    }

    @Test
    fun `persisted location loaded on viewmodel init restores pin, label, and bearing`() {
        val persisted = PersistedQiblaLocation(
            state = QiblaLocationState(
                selectedLocation = alexandria,
                isLocationManuallyPinned = true,
            ),
            label = "Alexandria",
        )
        val source = FakeSensorSource()
        val vm = createVm(
            sensorSource = source,
            locationRepository = FakeLocationRepository(persisted),
        )

        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)
        assertEquals("Alexandria", vm.uiState.value.locationLabel)
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(alexandria, source.lastUpdatedPoint)
        val expectedBearing = (
            com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(alexandria)
                as QiblaBearingResult.Bearing
            ).degreesFromTrueNorth
        assertEquals(expectedBearing, vm.uiState.value.qiblaBearingDeg!!, 1e-6)

        vm.onGpsFix(LocationFix(giza, accuracyMeters = 55f))
        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
    }

    @Test
    fun `weak gps uses 50m threshold and omits passive accuracy banners inside location picker`() {
        val vm = createVm()
        // 40m indoor GPS is below 50m threshold -> EXACT (no noisy indoor warning)
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 40f), hasFineLocationPermission = true)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertEquals(LocationAccuracyTier.EXACT, vm.uiState.value.locationAccuracyTier)
        assertFalse(vm.uiState.value.showWeakGpsChip)

        // 60m indoor GPS exceeds 50m threshold -> WEAK_INDOOR on Step 1, silent inside Picker
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 60f), hasFineLocationPermission = true)
        assertEquals(LocationAccuracyTier.WEAK_INDOOR, vm.uiState.value.locationAccuracyTier)
        assertTrue(vm.uiState.value.showWeakGpsChip)
        assertFalse(vm.uiState.value.showApproximateLocationChip)

        vm.openPanPin()
        assertFalse(vm.uiState.value.showWeakGpsHintInPanPin)
        assertFalse(vm.uiState.value.showApproximateLocationHintInPanPin)

        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 1200f), hasFineLocationPermission = false)
        assertEquals(LocationAccuracyTier.APPROXIMATE, vm.uiState.value.locationAccuracyTier)
        assertFalse(vm.uiState.value.showWeakGpsHintInPanPin)
        assertFalse(vm.uiState.value.showApproximateLocationHintInPanPin)

        vm.cancelPanPin()
        assertTrue(vm.uiState.value.showApproximateLocationChip)
        assertFalse(vm.uiState.value.showWeakGpsChip)
    }

    @Test
    fun `panning far from search result clears stale label`() {
        val cairoResult = QiblaSearchResult("Cairo", "Egypt", cairo, isOfflineFallback = true)
        val vm = createVm()
        vm.openPanPin()
        vm.onSearchResultSelected(cairoResult)
        assertEquals("Cairo", vm.uiState.value.pendingPinLabel)

        vm.onPanPinCameraTargetChanged(alexandria)
        assertNull(vm.uiState.value.pendingPinLabel)
    }

    @Test
    fun `GPS replaces the pin as the geomagnetic reference without changing the selected bearing`() {
        val london = GeoPoint(latitude = 51.5074, longitude = -0.1278)
        val source = FakeSensorSource()
        val vm = createVm(sensorSource = source)

        vm.setLocation(london, label = "London", isManuallyPinned = true)
        assertEquals(london, source.lastUpdatedPoint)

        val londonBearing = (
            com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(london)
                as QiblaBearingResult.Bearing
            ).degreesFromTrueNorth
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 10f), label = "Cairo")
        assertEquals(cairo, source.lastUpdatedPoint)
        assertEquals(london, vm.uiState.value.locationState.selectedLocation)
        assertEquals("London", vm.uiState.value.locationLabel)
        assertEquals(londonBearing, vm.uiState.value.qiblaBearingDeg!!, 1e-6)
    }

    @Test
    fun `setLocation unpinned does not overwrite pinned bearing or label`() {
        val london = GeoPoint(latitude = 51.5074, longitude = -0.1278)
        val source = FakeSensorSource()
        val vm = createVm(sensorSource = source)

        vm.setLocation(london, label = "London", isManuallyPinned = true)
        val londonBearing = vm.uiState.value.bearingResult

        vm.setLocation(cairo, label = "Cairo", isManuallyPinned = false)
        assertEquals(london, vm.uiState.value.locationState.selectedLocation)
        assertEquals("London", vm.uiState.value.locationLabel)
        assertEquals(londonBearing, vm.uiState.value.bearingResult)
        assertEquals(cairo, vm.uiState.value.locationState.gpsFix?.point)
        assertEquals(cairo, source.lastUpdatedPoint)
    }

    @Test
    fun `transient UNAVAILABLE magnetic report is ignored while hasMagnetometer is true`() {
        val vm = createVm()
        vm.setLocation(cairo, "Cairo")
        assertTrue(vm.uiState.value.hasMagnetometer)
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))

        vm.onMagneticHealthReport(
            MagneticHealthReport(
                health = MagneticHealth.UNAVAILABLE,
                measuredMicroTesla = null,
                expectedMicroTesla = 43.0,
                inclinationErrorDeg = null,
                fieldVarianceMicroTesla = null,
                gyroMagMismatchDeg = null,
                reasons = listOf("Non-finite sample"),
            ),
        )
        assertTrue("Hardware capability must not be permanently cleared", vm.uiState.value.hasMagnetometer)
        assertEquals(MagneticHealth.CLEAN, vm.uiState.value.magneticHealth)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)
        assertFalse("Dropout must revoke trusted Compass alignment", vm.uiState.value.isAligned)
    }

    @Test
    fun `heading deadband suppresses tiny UI emissions while converging internally`() = runBlocking {
        val vm = createVm()
        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!
        val emissions = mutableListOf<Double>()
        val job = launch {
            vm.uiState.collect { emissions.add(it.headingDeg) }
        }
        kotlinx.coroutines.yield()

        vm.onHeadingReading(heading(qibla + 9.0))
        val afterFirst = emissions.size

        repeat(10) { vm.onHeadingReading(heading(qibla + 9.05)) }
        assertEquals(afterFirst, emissions.size)

        driveHeadingUntilSettled(vm, qibla + 7.5, steps = 60)
        assertTrue(vm.uiState.value.isAligned)

        job.cancel()
    }

    @Test
    fun `default pan pin center yields directional bearing and turn cues handle Kaaba and null arrow`() {
        val defaultBearing = com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(
            QiblaViewModel.DEFAULT_PAN_PIN_CENTER,
        )
        assertTrue(defaultBearing is QiblaBearingResult.Bearing)

        val atKaabaState = QiblaUiState(
            locationState = QiblaLocationState(
                selectedLocation = com.islamnotify.qibla.domain.math.QiblaCalculator.KAABA,
                isLocationManuallyPinned = true,
            ),
            bearingResult = QiblaBearingResult.AtKaaba,
        )
        assertEquals(TurnCueKind.AT_KAABA, resolveTurnCue(atKaabaState))

        val antipodalState = QiblaUiState(
            locationState = QiblaLocationState(
                selectedLocation = com.islamnotify.qibla.domain.math.QiblaCalculator.KAABA_ANTIPODE,
                isLocationManuallyPinned = true,
            ),
            bearingResult = QiblaBearingResult.Antipodal,
        )
        assertEquals(TurnCueKind.ANTIPODAL, resolveTurnCue(antipodalState))

        val nullArrowState = QiblaUiState(
            locationState = QiblaLocationState(
                selectedLocation = cairo,
                isLocationManuallyPinned = true,
            ),
            bearingResult = null,
        )
        assertEquals(TurnCueKind.BEARING_UNAVAILABLE, resolveTurnCue(nullArrowState))

        val noMagState = QiblaUiState(
            hasMagnetometer = false,
            locationState = QiblaLocationState(
                selectedLocation = cairo,
                isLocationManuallyPinned = true,
            ),
            bearingResult = com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(cairo),
        )
        assertEquals(TurnCueKind.COMPASS_UNAVAILABLE, resolveTurnCue(noMagState))
    }

    @Test
    fun `location-only caution near Kaaba does not surface misleading magnetic banner`() {
        val nearKaaba = GeoPoint(latitude = 21.422487, longitude = 39.827106) // ~93m east of Kaaba
        val vm = createVm()
        vm.onGpsFix(LocationFix(nearKaaba, accuracyMeters = 40f), label = "Makkah", hasFineLocationPermission = true)
        vm.onHeadingReading(heading(270.0))
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }

        assertEquals(MagneticHealth.CAUTION, vm.uiState.value.basicCompassHealth)
        assertTrue(vm.uiState.value.isCompassLocationOnlyCaution)
        assertNull(vm.uiState.value.suggestion)
    }

    @Test
    fun `subsequent loadAppLocationIfPermitted keeps existing compass visible while refreshing`() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var callCount = 0
        val appSource = object : QiblaAppLocationSource {
            override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix {
                callCount++
                if (callCount >= 2) gate.await()
                return QiblaAppLocationFix(
                    fix = LocationFix(cairo, accuracyMeters = 12f),
                    label = "Cairo",
                    hasFineLocationPermission = true,
                )
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = object : QiblaLocationSearchRepository {
                override suspend fun search(query: String): List<QiblaSearchResult> = emptyList()
            },
            overrideScope = scope,
            appLocationSource = appSource,
        )

        withTimeout(1_000L) {
            vm.uiState.first { !it.isCompassLocationRefreshing && it.hasCompassLocation }
        }
        assertFalse(vm.uiState.value.isCompassLocationRefreshing)

        val refreshJob = launch { vm.loadAppLocationIfPermitted() }
        kotlinx.coroutines.yield()
        assertFalse(
            "Returning to Qibla must not blank a valid compass back to Getting ready",
            vm.uiState.value.isCompassLocationRefreshing,
        )
        assertTrue(vm.uiState.value.hasCompassLocation)

        gate.complete(Unit)
        refreshJob.join()
    }

    @Test
    fun `openHelp honors initialStepIndex and closeHelp resets it to zero`() {
        val vm = createVm()
        vm.openHelp(COMPASS_CALIBRATION_STEP_INDEX)
        assertTrue(vm.uiState.value.isHelpSheetOpen)
        assertEquals(COMPASS_CALIBRATION_STEP_INDEX, vm.uiState.value.helpInitialStepIndex)

        vm.closeHelp()
        assertFalse(vm.uiState.value.isHelpSheetOpen)
        assertEquals(0, vm.uiState.value.helpInitialStepIndex)

        vm.openHelp(-3)
        assertEquals(0, vm.uiState.value.helpInitialStepIndex)
    }

    @Test
    fun `slow persisted location stays in initial loading state instead of flashing empty screen`() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<PersistedQiblaLocation>()
        val slowRepo = object : QiblaLocationRepository {
            override val persistedLocation: Flow<PersistedQiblaLocation> = kotlinx.coroutines.flow.flow {
                emit(gate.await())
            }
            override val state: Flow<QiblaLocationState> = kotlinx.coroutines.flow.emptyFlow()
            override suspend fun savePinnedLocation(point: GeoPoint, label: String?) = Unit
            override suspend fun saveGpsSelection(point: GeoPoint, label: String?) = Unit
            override suspend fun clearManualPin() = Unit
        }
        val vm = createVm(locationRepository = slowRepo)

        // While DataStore is still loading, UI must show Compass Loading — NEVER EmptyLocationBody
        assertTrue(vm.uiState.value.isInitialLocationLoading)
        assertFalse(vm.uiState.value.hasSelectedLocation)
        assertEquals(TurnCueKind.COMPASS_WAITING, resolveTurnCue(vm.uiState.value))

        gate.complete(
            PersistedQiblaLocation(
                state = QiblaLocationState(selectedLocation = cairo, isLocationManuallyPinned = true),
                label = "Cairo",
            ),
        )
        withTimeout(1_000L) {
            vm.uiState.first { !it.isInitialLocationLoading && it.hasSelectedLocation }
        }
        assertFalse(vm.uiState.value.isInitialLocationLoading)
        assertEquals(cairo, vm.uiState.value.locationState.selectedLocation)
        assertEquals("Cairo", vm.uiState.value.locationLabel)
    }

    @Test
    fun `empty startup with no permission finishes initial loading cleanly into empty state`() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<QiblaAppLocationFix?>()
        val appSource = object : QiblaAppLocationSource {
            override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? = gate.await()
        }
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            appLocationSource = appSource,
        )

        assertTrue(vm.uiState.value.isInitialLocationLoading)
        assertEquals(TurnCueKind.COMPASS_WAITING, resolveTurnCue(vm.uiState.value))

        gate.complete(null)
        withTimeout(1_000L) {
            vm.uiState.first { !it.isInitialLocationLoading }
        }
        assertFalse(vm.uiState.value.isInitialLocationLoading)
        assertFalse(vm.uiState.value.hasSelectedLocation)
    }

    @Test
    fun `brief tilt jolt is ignored and sustained tilt freezes dial heading instead of snapping north`() {
        var elapsed = 1_000L
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { elapsed },
            elapsedMillis = { elapsed },
        )
        vm.setLocation(cairo, "Cairo")
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(98.0))
        assertTrue(vm.uiState.value.hasLiveBasicCompassDial)
        assertEquals(98.0, vm.uiState.value.activeHeadingDeg, 1e-6)
        val levelArrow = vm.uiState.value.relativeArrowDeg!!

        // Brief 200ms tilt jolt (< 280ms dwell) must NOT flash tilt overlay or twitch arrow
        repeat(4) {
            elapsed += 50L
            vm.onHeadingReading(heading(215.0, tilted = true))
            assertFalse("Brief tilt jolt must be debounced", vm.uiState.value.isTooTilted)
            assertEquals("Arrow must hold steady during dwell", 98.0, vm.uiState.value.activeHeadingDeg, 1e-6)
        }

        // Return flat resets dwell timer cleanly
        elapsed += 50L
        vm.onHeadingReading(heading(98.0, tilted = false))
        assertFalse(vm.uiState.value.isTooTilted)

        // Sustained tilt >= 280ms enters tilt while keeping dial heading & arrow calmly frozen
        elapsed += 50L
        vm.onHeadingReading(heading(240.0, tilted = true)) // dwell starts
        assertFalse(vm.uiState.value.isTooTilted)
        elapsed += QiblaViewModel.TILT_ENTER_DWELL_MS
        vm.onHeadingReading(heading(245.0, tilted = true)) // dwell met

        val tiltedState = vm.uiState.value
        assertTrue(tiltedState.isTooTilted)
        assertFalse(tiltedState.isAligned)
        assertFalse(tiltedState.canShowBasicCompassDirection)
        assertTrue(tiltedState.hasLiveBasicCompassDial)
        assertEquals(TurnCueKind.TILTED, resolveTurnCue(tiltedState))
        assertEquals("Heading must stay frozen instead of snapping to 0", 98.0, tiltedState.activeHeadingDeg, 1e-6)
        assertEquals("Arrow must remain frozen underneath frosted overlay", levelArrow, tiltedState.relativeArrowDeg!!, 1e-6)

        // Leveling back flat immediately exits tilt and updates to fresh heading
        elapsed += 50L
        vm.onHeadingReading(heading(136.0, tilted = false))
        assertFalse(vm.uiState.value.isTooTilted)
        assertEquals(136.0, vm.uiState.value.activeHeadingDeg, 1e-6)
    }

    @Test
    fun `onSessionPaused and onSessionResumed reset stale tilt, re-arm suggestions, and coalesce gps`() = runBlocking {
        var elapsed = 10_000L
        var gpsCalls = 0
        var availableFix: QiblaAppLocationFix? = QiblaAppLocationFix(
            fix = LocationFix(cairo, accuracyMeters = 12f),
            label = "Cairo",
            hasFineLocationPermission = true,
        )
        val appSource = object : QiblaAppLocationSource {
            override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? {
                gpsCalls++
                return availableFix
            }
        }
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { elapsed },
            appLocationSource = appSource,
            elapsedMillis = { elapsed },
        )

        assertEquals(1, gpsCalls)

        // Immediate cold-start resume within debounce window does NOT fire duplicate GPS fetch
        elapsed += 200L
        vm.onSessionResumed()
        assertEquals("Cold-start resume should coalesce duplicate GPS request", 1, gpsCalls)

        // Enter interference, dismiss suggestion, and tilt phone before pausing (e.g., phone in pocket)
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            elapsed += 40L
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        vm.onHeadingReading(heading(120.0))
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)
        vm.dismissSuggestion()
        assertNull(vm.uiState.value.suggestion)

        elapsed += 40L
        vm.onHeadingReading(heading(120.0, tilted = true))
        elapsed += QiblaViewModel.TILT_ENTER_DWELL_MS
        vm.onHeadingReading(heading(120.0, tilted = true))
        assertTrue(vm.uiState.value.isTooTilted)

        // Pause and resume 2s later
        vm.onSessionPaused()
        elapsed += QiblaViewModel.RESUME_LOCATION_DEBOUNCE_MS + 500L
        vm.onSessionResumed()

        assertFalse("Stale tilt must clear on resume", vm.uiState.value.isTooTilted)
        assertEquals("Dismissed suggestion must re-arm after pause/resume", QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)
        assertEquals("Real resume after debounce refreshes GPS cleanly", 2, gpsCalls)
        assertFalse("Resume refresh must not blank working compass", vm.uiState.value.isCompassLocationRefreshing)

        // Revoking permission in Settings while backgrounded clears GPS cleanly on resume
        availableFix = null
        vm.onSessionPaused()
        elapsed += QiblaViewModel.RESUME_LOCATION_DEBOUNCE_MS + 500L
        vm.onSessionResumed()
        assertEquals(3, gpsCalls)
        assertNull(vm.uiState.value.locationState.gpsFix)
    }

    @Test
    fun `resume immediately recovers from missing location when user grants permission in settings`() = runBlocking {
        var elapsed = 10_000L
        var availableFix: QiblaAppLocationFix? = null
        var gpsCalls = 0
        val appSource = object : QiblaAppLocationSource {
            override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? {
                gpsCalls++
                return availableFix
            }
        }
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { elapsed },
            appLocationSource = appSource,
            elapsedMillis = { elapsed },
        )

        assertFalse(vm.uiState.value.hasSelectedLocation)
        assertFalse(vm.uiState.value.isInitialLocationLoading)
        assertEquals(1, gpsCalls)

        // User grants permission in Settings and returns quickly (< 1500ms) -> must NOT debounce away!
        availableFix = QiblaAppLocationFix(
            fix = LocationFix(cairo, accuracyMeters = 15f),
            label = "Cairo",
            hasFineLocationPermission = true,
        )
        vm.onSessionPaused()
        elapsed += 400L
        vm.onSessionResumed()

        assertEquals(2, gpsCalls)
        assertTrue(vm.uiState.value.hasSelectedLocation)
        assertEquals("Cairo", vm.uiState.value.locationLabel)
    }

    @Test
    fun `manual drag without pinning sets one-time location shared across compass and map while preserving saved pin on disk`() {
        val locationRepo = FakeLocationRepository()
        val searchRepo = FakeSearchRepository(reverseHandler = { "Alexandria" })
        val vm = createVm(locationRepository = locationRepo, searchRepository = searchRepo)
        vm.setLocation(cairo, "Cairo", isManuallyPinned = true)

        vm.openPanPin()
        assertEquals(LocationPickerDraftMode.PINNED, vm.uiState.value.panPinDraftMode)
        vm.onPanPinCameraTargetChanged(alexandria)
        assertEquals(LocationPickerDraftMode.ONE_TIME, vm.uiState.value.panPinDraftMode)
        vm.confirmPanPinSelection()

        assertEquals(ActiveLocationMode.ONE_TIME, vm.uiState.value.activeLocationMode)
        assertEquals(alexandria, vm.uiState.value.activeLocationPoint)
        assertEquals("Alexandria", vm.uiState.value.activeLocationLabel)
        assertTrue(locationRepo.savedPins.isEmpty())
        assertEquals(0, locationRepo.clearManualPinCalls)
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(cairo, vm.uiState.value.locationState.selectedLocation)

        // Switching to Manual Map and back to Compass preserves the exact same one-time spot!
        vm.selectMethod(QiblaMode.MANUAL_MAP)
        assertEquals(ActiveLocationMode.ONE_TIME, vm.uiState.value.activeLocationMode)
        assertEquals(alexandria, vm.uiState.value.effectiveManualOrigin)
        assertEquals("Alexandria", vm.uiState.value.activeLocationLabel)

        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(ActiveLocationMode.ONE_TIME, vm.uiState.value.activeLocationMode)
        assertEquals(alexandria, vm.uiState.value.activeLocationPoint)
        assertEquals("Alexandria", vm.uiState.value.activeLocationLabel)
    }

    @Test
    fun `tapping gps button in picker clears saved pin on confirm and returns to live gps`() {
        val locationRepo = FakeLocationRepository()
        val vm = createVm(locationRepository = locationRepo)
        vm.onGpsFix(LocationFix(giza, accuracyMeters = 10f), label = "Giza", hasFineLocationPermission = true)
        vm.setLocation(alexandria, "Alexandria", isManuallyPinned = true)

        vm.openPanPin()
        assertEquals(LocationPickerDraftMode.PINNED, vm.uiState.value.panPinDraftMode)
        vm.selectPanPinGpsMode()
        assertEquals(LocationPickerDraftMode.GPS, vm.uiState.value.panPinDraftMode)
        assertTrue(vm.uiState.value.panPinDraftWillClearPin)

        // Cancel leaves saved pin untouched (initial unpinned GPS fix already persisted once)
        vm.cancelPanPin()
        assertEquals(ActiveLocationMode.PINNED, vm.uiState.value.activeLocationMode)
        assertEquals(alexandria, vm.uiState.value.activeLocationPoint)
        assertEquals(listOf(giza to "Giza"), locationRepo.savedGps)

        // Open again, tap GPS, confirm -> clears saved pin on disk & switches to GPS
        vm.openPanPin()
        vm.selectPanPinGpsMode()
        vm.confirmPanPinSelection()

        assertEquals(ActiveLocationMode.GPS, vm.uiState.value.activeLocationMode)
        assertEquals(giza, vm.uiState.value.activeLocationPoint)
        assertEquals("Giza", vm.uiState.value.activeLocationLabel)
        assertFalse(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(2, locationRepo.savedGps.size)
        assertEquals(giza to "Giza", locationRepo.savedGps.last())
    }

    @Test
    fun `unpinning falls back to gps when available and keeps one-time coordinates when offline without gps`() {
        // Case 1: With GPS available
        val repoWithGps = FakeLocationRepository()
        val vmWithGps = createVm(locationRepository = repoWithGps)
        vmWithGps.onGpsFix(LocationFix(giza, accuracyMeters = 12f), label = "Giza", hasFineLocationPermission = true)
        vmWithGps.setLocation(alexandria, "Alexandria", isManuallyPinned = true)

        vmWithGps.openPanPin()
        vmWithGps.togglePanPinPinned()
        assertEquals(LocationPickerDraftMode.GPS, vmWithGps.uiState.value.panPinDraftMode)
        vmWithGps.confirmPanPinSelection()
        assertEquals(ActiveLocationMode.GPS, vmWithGps.uiState.value.activeLocationMode)
        assertEquals(giza, vmWithGps.uiState.value.activeLocationPoint)
        assertFalse(vmWithGps.uiState.value.locationState.isLocationManuallyPinned)

        // Case 2: Without GPS available -> unpinning keeps spot as ONE_TIME instead of blank screen
        val repoNoGps = FakeLocationRepository()
        val vmNoGps = createVm(locationRepository = repoNoGps)
        vmNoGps.setLocation(alexandria, "Alexandria", isManuallyPinned = true)
        assertNull(vmNoGps.uiState.value.locationState.gpsFix)

        vmNoGps.openPanPin()
        vmNoGps.togglePanPinPinned()
        assertEquals(LocationPickerDraftMode.ONE_TIME, vmNoGps.uiState.value.panPinDraftMode)
        assertTrue(vmNoGps.uiState.value.panPinDraftWillClearPin)
        vmNoGps.confirmPanPinSelection()

        assertTrue("Screen must never go empty after unpinning offline", vmNoGps.uiState.value.hasSelectedLocation)
        assertEquals(ActiveLocationMode.ONE_TIME, vmNoGps.uiState.value.activeLocationMode)
        assertEquals(alexandria, vmNoGps.uiState.value.activeLocationPoint)
        assertFalse(vmNoGps.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(1, repoNoGps.clearManualPinCalls)
    }

    @Test
    fun `reverse geocode updates pinned label on disk and handles failures and stale callbacks safely`() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<String?>()
        var callCount = 0
        val locationRepo = FakeLocationRepository()
        val searchRepo = FakeSearchRepository(
            reverseHandler = { point ->
                callCount++
                if (callCount == 1) gate.await() else if (point == giza) error("network down") else "Alexandria"
            },
        )
        val vm = createVm(locationRepository = locationRepo, searchRepository = searchRepo)
        vm.setLocation(cairo, "Cairo")

        // 1st drag -> slow reverse geocode in flight
        vm.openPanPin()
        vm.onPanPinCameraTargetChanged(alexandria)
        vm.confirmPanPinSelection()
        assertEquals(alexandria, vm.uiState.value.activeLocationPoint)
        assertNull(vm.uiState.value.activeLocationLabel)

        // 2nd drag -> moves to Giza where reverse geocode throws (failed fetch)
        vm.openPanPin()
        vm.onPanPinCameraTargetChanged(giza)
        vm.confirmPanPinSelection()
        assertEquals(giza, vm.uiState.value.activeLocationPoint)
        assertNull("Failed city fetch falls back cleanly to null without crashing", vm.uiState.value.activeLocationLabel)

        // Late completion of 1st slow callback MUST NOT overwrite Giza's label!
        gate.complete("StaleCity")
        yieldOnce()
        assertNull("Stale reverse geocode must never overwrite newer location", vm.uiState.value.activeLocationLabel)

        // 3rd drag -> pin at Alexandria; reverse geocode succeeds and updates persisted pin label
        vm.openPanPin()
        vm.onPanPinCameraTargetChanged(alexandria)
        vm.togglePanPinPinned()
        vm.confirmPanPinSelection()
        assertEquals(ActiveLocationMode.PINNED, vm.uiState.value.activeLocationMode)
        assertEquals("Alexandria", vm.uiState.value.activeLocationLabel)
        assertEquals(alexandria to "Alexandria", locationRepo.savedPins.last())
    }

    @Test
    fun `unified locationAccuracyTier distinguishes indoor weak gps outside mecca from bearing unreliable near kaaba`() {
        val vm = createVm()
        // Outside Mecca with weak 85m GPS -> WEAK_INDOOR (bearing error < 0.01 deg)
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 85f), label = "Cairo", hasFineLocationPermission = true)
        assertEquals(LocationAccuracyTier.WEAK_INDOOR, vm.uiState.value.locationAccuracyTier)

        // Approximate permission outside Mecca -> APPROXIMATE
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 85f), label = "Cairo", hasFineLocationPermission = false)
        assertEquals(LocationAccuracyTier.APPROXIMATE, vm.uiState.value.locationAccuracyTier)

        // Near Kaaba (200m away) with 60m GPS -> BEARING_UNRELIABLE (> 8 deg error)
        val nearKaaba = GeoPoint(21.4243, 39.8262)
        vm.onGpsFix(LocationFix(nearKaaba, accuracyMeters = 60f), label = "Makkah", hasFineLocationPermission = true)
        assertEquals(LocationAccuracyTier.BEARING_UNRELIABLE, vm.uiState.value.locationAccuracyTier)

        // Pinning or dragging to exact spot clears GPS uncertainty -> EXACT
        vm.openPanPin()
        vm.onPanPinCameraTargetChanged(GeoPoint(21.4250, 39.8270))
        vm.confirmPanPinSelection()
        assertEquals(LocationAccuracyTier.EXACT, vm.uiState.value.locationAccuracyTier)
    }

    @Test
    fun `submitSearch forwards current picker target as proximity biasPoint`() {
        val searchRepo = FakeSearchRepository()
        val vm = createVm(searchRepository = searchRepo)
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 10f), label = "Cairo", hasFineLocationPermission = true)

        vm.openPanPin()
        vm.onSearchQueryChanged("مسجد آل حسن")
        vm.submitSearch()

        assertEquals(listOf("مسجد آل حسن"), searchRepo.recordedQueries)
        assertEquals(listOf<GeoPoint?>(cairo), searchRepo.recordedBiasPoints)
    }

    @Test
    fun `P1-06 sub-meter GPS drift preserves live dial and WMM while movement over 5km re-anchors`() {
        val source = FakeSensorSource()
        val vm = createVm(sensorSource = source)
        val initialPoint = GeoPoint(30.044400, 31.235700)
        vm.onGpsFix(LocationFix(initialPoint, accuracyMeters = 10f), label = "Cairo", hasFineLocationPermission = true)
        assertEquals(1, source.updateLocationCalls)
        assertEquals(initialPoint, source.lastUpdatedPoint)

        val qibla = vm.uiState.value.qiblaBearingDeg!!
        driveHeadingUntilSettled(vm, qibla)
        assertTrue(vm.uiState.value.hasLiveBasicCompassDial)
        assertTrue(resolveTurnCue(vm.uiState.value) != TurnCueKind.COMPASS_WAITING)

        // Sub-meter drift must NOT reset the compass dial or re-anchor WMM.
        val driftedPoint = GeoPoint(30.044415, 31.235700)
        vm.onGpsFix(LocationFix(driftedPoint, accuracyMeters = 10f), label = "Cairo", hasFineLocationPermission = true)
        assertTrue(vm.uiState.value.hasLiveBasicCompassDial)
        assertTrue(resolveTurnCue(vm.uiState.value) != TurnCueKind.COMPASS_WAITING)
        assertEquals(1, source.updateLocationCalls)

        // Moving > 5 km DOES re-anchor WMM.
        val movedFarPoint = GeoPoint(30.100000, 31.235700) // ~6.2 km north of Cairo
        vm.onGpsFix(LocationFix(movedFarPoint, accuracyMeters = 10f), label = "North Cairo", hasFineLocationPermission = true)
        assertEquals(2, source.updateLocationCalls)
        assertEquals(movedFarPoint, source.lastUpdatedPoint)
    }

    @Test
    fun `P1-11 alternating CAUTION and CLEAN throttles alignment haptics within cooldown and re-emits after`() = runBlocking {
        var elapsed = 10_000L
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { elapsed },
            elapsedMillis = { elapsed },
        )
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        yieldOnce()

        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(qibla))
        yieldOnce()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)

        // Alternate CAUTION/CLEAN every 500ms while aligned inside the 2_500ms cooldown window.
        elapsed += 500L
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CAUTION))
        assertFalse(vm.uiState.value.isAligned)

        elapsed += 500L // +1_000ms from first haptic
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        vm.onHeadingReading(heading(qibla))
        yieldOnce()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals("Second haptic must be suppressed within cooldown", 1, haptics.size)

        elapsed += 500L
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CAUTION))
        assertFalse(vm.uiState.value.isAligned)

        elapsed += 500L // +2_000ms from first haptic
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        vm.onHeadingReading(heading(qibla))
        yieldOnce()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals("Haptic must still be suppressed before 2_500ms elapsed", 1, haptics.size)

        elapsed += 500L
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CAUTION))
        assertFalse(vm.uiState.value.isAligned)

        elapsed += 500L // +3_000ms from first haptic (>= 2_500ms)
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        vm.onHeadingReading(heading(qibla))
        yieldOnce()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals("Haptic must fire again after cooldown elapses", 2, haptics.size)

        job.cancel()
    }

    @Test
    fun `P1-04 closed sensor streams set hasCompassSensorTimedOut and valid readings clear it`() = runBlocking {
        val vm = createVm(sensorSource = FakeSensorSource(headings = emptyFlow(), healths = emptyFlow()))
        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!

        val job = launch(Dispatchers.Default) { vm.collectSensors() }
        try {
            withTimeout(2_000L) {
                vm.uiState.first { it.hasCompassSensorTimedOut }
            }
            assertTrue(vm.uiState.value.hasCompassSensorTimedOut)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

            // Valid heading + field readings clear timeout immediately.
            vm.onHeadingReading(heading(qibla))
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
            assertFalse(vm.uiState.value.hasCompassSensorTimedOut)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `P1-10 anchored GPS label Cairo is never reused after traveling to London with null label`() {
        val london = GeoPoint(latitude = 51.5074, longitude = -0.1278)
        val locationRepo = FakeLocationRepository()
        val vm = createVm(locationRepository = locationRepo)

        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 10f), label = "Cairo", hasFineLocationPermission = true)
        assertEquals("Cairo", vm.uiState.value.locationLabel)

        vm.onGpsFix(LocationFix(london, accuracyMeters = 10f), label = null, hasFineLocationPermission = true)
        assertTrue("London fix must not inherit Cairo label", vm.uiState.value.locationLabel != "Cairo")

        // Pin Alexandria so selectPanPinGpsMode and recenterOnGps exercise GPS label resolution.
        vm.setLocation(alexandria, "Alexandria", isManuallyPinned = true)

        vm.openPanPin()
        vm.selectPanPinGpsMode()
        assertTrue("selectPanPinGpsMode must not label London as Cairo", vm.uiState.value.pendingPinLabel != "Cairo")

        vm.confirmPanPinSelection()
        assertTrue("confirmPanPinSelection must not label London as Cairo", vm.uiState.value.locationLabel != "Cairo")
        assertTrue(
            "Saved London GPS selection must not carry Cairo label",
            locationRepo.savedGps.last().second != "Cairo",
        )

        vm.setLocation(alexandria, "Alexandria", isManuallyPinned = true)
        vm.recenterOnGps()
        assertTrue("recenterOnGps must not label London as Cairo", vm.uiState.value.locationLabel != "Cairo")
        assertTrue(
            "Recentered London GPS selection must not carry Cairo label",
            locationRepo.savedGps.last().second != "Cairo",
        )
    }

    @Test
    fun `P1-03 revoked permission clears unpinned GPS location while preserving manual pin`() = runBlocking {
        // Case 1: unpinned GPS location is cleared when permission is revoked.
        var hasPerm = true
        var fix: QiblaAppLocationFix? = QiblaAppLocationFix(
            fix = LocationFix(cairo, accuracyMeters = 10f),
            label = "Cairo",
            hasFineLocationPermission = true,
        )
        val appSource = object : QiblaAppLocationSource {
            override fun hasAnyLocationPermission(): Boolean = hasPerm
            override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? = fix
        }
        val vmUnpinned = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            appLocationSource = appSource,
        )
        assertEquals(cairo, vmUnpinned.uiState.value.locationState.selectedLocation)
        assertEquals("Cairo", vmUnpinned.uiState.value.locationLabel)

        hasPerm = false
        fix = null
        vmUnpinned.loadAppLocationIfPermitted()
        assertNull(vmUnpinned.uiState.value.locationState.gpsFix)
        assertNull(vmUnpinned.uiState.value.locationState.selectedLocation)
        assertNull(vmUnpinned.uiState.value.locationLabel)
        assertNull(vmUnpinned.uiState.value.bearingResult)

        // Case 2: manually pinned location is preserved when permission is revoked.
        hasPerm = true
        fix = QiblaAppLocationFix(
            fix = LocationFix(cairo, accuracyMeters = 10f),
            label = "Cairo",
            hasFineLocationPermission = true,
        )
        val vmPinned = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(
                PersistedQiblaLocation(
                    state = QiblaLocationState(selectedLocation = alexandria, isLocationManuallyPinned = true),
                    label = "My Mosque",
                ),
            ),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            appLocationSource = appSource,
        )
        assertEquals(alexandria, vmPinned.uiState.value.locationState.selectedLocation)
        assertEquals("My Mosque", vmPinned.uiState.value.locationLabel)

        hasPerm = false
        fix = null
        vmPinned.loadAppLocationIfPermitted()
        assertNull(vmPinned.uiState.value.locationState.gpsFix)
        assertEquals(alexandria, vmPinned.uiState.value.locationState.selectedLocation)
        assertEquals("My Mosque", vmPinned.uiState.value.locationLabel)
        assertTrue(vmPinned.uiState.value.locationState.isLocationManuallyPinned)
    }

    @Test
    fun `P2-07 clearing search query cancels in-flight search and resets isSearching without late results`() = runBlocking {
        val gate = kotlinx.coroutines.CompletableDeferred<List<QiblaSearchResult>>()
        var cancelled = false
        val searchRepo = FakeSearchRepository(
            handler = {
                try {
                    gate.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    cancelled = true
                    throw e
                }
            },
        )
        val vm = createVm(searchRepository = searchRepo)
        vm.openPanPin()
        vm.onSearchQueryChanged("Alex")
        vm.submitSearch()
        assertTrue(vm.uiState.value.isSearching)

        vm.onSearchQueryChanged("")
        assertFalse(vm.uiState.value.isSearching)
        assertTrue("In-flight search job must be cancelled", cancelled)
        assertTrue(vm.uiState.value.searchResults.isEmpty())
        assertFalse(vm.uiState.value.hasSearched)

        gate.complete(listOf(QiblaSearchResult("Alexandria", "Egypt", alexandria, isOfflineFallback = false)))
        yieldOnce()
        assertTrue("Late results must never repopulate after clearing query", vm.uiState.value.searchResults.isEmpty())
        assertFalse(vm.uiState.value.hasSearched)
        assertFalse(vm.uiState.value.isSearching)
    }

    @Test
    fun `P1-12 LocationOff refresh result maps to ManualLocationRefreshStatus LOCATION_OFF`() = runBlocking {
        val appSource = object : QiblaAppLocationSource {
            override suspend fun getLastKnownFixIfPermitted(): QiblaAppLocationFix? = null
            override suspend fun refreshCurrentFixIfPermitted(): com.islamnotify.qibla.data.location.QiblaLocationRefreshResult =
                com.islamnotify.qibla.data.location.QiblaLocationRefreshResult.LocationOff
        }
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            appLocationSource = appSource,
        )

        vm.refreshManualMapLocation()
        assertEquals(ManualLocationRefreshStatus.LOCATION_OFF, vm.uiState.value.manualLocationRefreshStatus)

        vm.openPanPin()
        vm.selectPanPinGpsMode()
        assertEquals(ManualLocationRefreshStatus.LOCATION_OFF, vm.uiState.value.panPinGpsFeedback)
    }

    @Test
    fun `P2-11 duplicate timestamps after clock advances do not bypass tilt dwell`() {
        var elapsed = 1_000L
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { elapsed },
            elapsedMillis = { elapsed },
        )
        vm.setLocation(cairo, "Cairo")
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }

        // Advance clock once so hasObservedAdvancingClock becomes true.
        vm.onHeadingReading(heading(120.0, tilted = false))
        elapsed += 50L
        vm.onHeadingReading(heading(120.0, tilted = false))

        // Two tilted samples at the exact same timestamp (delta == 0ms) must NOT bypass dwell.
        elapsed += 50L
        vm.onHeadingReading(heading(120.0, tilted = true))
        assertFalse(vm.uiState.value.isTooTilted)
        vm.onHeadingReading(heading(120.0, tilted = true))
        assertFalse("Zero delta must not bypass 280ms tilt dwell", vm.uiState.value.isTooTilted)

        // Just before dwell completes -> still false.
        elapsed += QiblaViewModel.TILT_ENTER_DWELL_MS - 1L
        vm.onHeadingReading(heading(120.0, tilted = true))
        assertFalse(vm.uiState.value.isTooTilted)

        // At exact dwell threshold -> enters tilt.
        elapsed += 1L
        vm.onHeadingReading(heading(120.0, tilted = true))
        assertTrue(vm.uiState.value.isTooTilted)
    }

    private suspend fun yieldOnce() = kotlinx.coroutines.yield()
}
