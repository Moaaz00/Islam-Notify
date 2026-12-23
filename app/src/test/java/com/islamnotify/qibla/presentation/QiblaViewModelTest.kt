package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.PersistedQiblaLocation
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
        val gameRotations: Flow<Double> = emptyFlow(),
    ) : QiblaSensorSource {
        var lastUpdatedPoint: GeoPoint? = null
        var lastFopLocationAvailable: Boolean? = null

        override fun capabilities(): DeviceSensorCapabilities = caps

        override fun updateLocation(point: GeoPoint?) {
            lastUpdatedPoint = point
        }

        override fun setFopLocationAvailable(available: Boolean) {
            lastFopLocationAvailable = available
        }

        override fun headingReadings(): Flow<HeadingReading> = headings
        override fun magneticHealthReports(): Flow<MagneticHealthReport> = healths
        override fun gameRotationAzimuthDegrees(): Flow<Double> = gameRotations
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
    ) : QiblaLocationSearchRepository {
        val recordedQueries = mutableListOf<String>()

        override suspend fun search(query: String): List<QiblaSearchResult> {
            recordedQueries += query
            return handler(query)
        }
    }

    private fun createVm(
        sensorSource: QiblaSensorSource = FakeSensorSource(),
        locationRepository: QiblaLocationRepository = FakeLocationRepository(),
        searchRepository: QiblaLocationSearchRepository = FakeSearchRepository(),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    ): QiblaViewModel = QiblaViewModel(sensorSource, locationRepository, searchRepository, scope)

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

    private fun driveHeadingUntilSettled(vm: QiblaViewModel, targetDeg: Double, steps: Int = 60) {
        repeat(steps) { vm.onHeadingReading(heading(targetDeg)) }
    }

    @Test
    fun `alignment hysteresis enters at 8 deg, holds at 10 deg, exits above 12 deg`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        val qibla = (vm.uiState.value.bearingResult as QiblaBearingResult.Bearing).degreesFromTrueNorth

        // Start well away from Qibla
        vm.onHeadingReading(heading(qibla + 30.0))
        assertFalse(vm.uiState.value.isAligned)

        // Snap to 9° away -> not yet aligned (enter threshold is 8°)
        driveHeadingUntilSettled(vm, qibla + 9.0)
        assertFalse(vm.uiState.value.isAligned)

        // Move inside 8° -> enters aligned
        driveHeadingUntilSettled(vm, qibla + 7.5)
        assertTrue(vm.uiState.value.isAligned)

        // Drift to 10° -> stays aligned (exit threshold is 12°)
        driveHeadingUntilSettled(vm, qibla + 10.0)
        assertTrue(vm.uiState.value.isAligned)

        // Drift past 12° to 13° -> exits aligned
        driveHeadingUntilSettled(vm, qibla + 13.0)
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `haptic fires exactly once on false to true alignment transition`() = runBlocking {
        val vm = createVm(FakeSensorSource())
        val haptics = mutableListOf<Unit>()
        val collectorJob = launch {
            vm.hapticEvents.collect { haptics.add(it) }
        }
        // Yield so collector attaches before emitting
        kotlinx.coroutines.yield()

        vm.setLocation(cairo, "Cairo")
        val qibla = (vm.uiState.value.bearingResult as QiblaBearingResult.Bearing).degreesFromTrueNorth

        // First reading far away
        vm.onHeadingReading(heading(qibla + 45.0))
        assertEquals(0, haptics.size)

        // Enter alignment
        driveHeadingUntilSettled(vm, qibla + 5.0)
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)

        // Multiple ticks while staying aligned (and at 10° inside hysteresis band) must NOT re-fire
        repeat(10) { vm.onHeadingReading(heading(qibla + 2.0)) }
        driveHeadingUntilSettled(vm, qibla + 10.0)
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)

        // Leave alignment (> 12°), then re-enter -> fires a second time
        driveHeadingUntilSettled(vm, qibla + 20.0)
        assertFalse(vm.uiState.value.isAligned)
        driveHeadingUntilSettled(vm, qibla + 4.0)
        kotlinx.coroutines.yield()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(2, haptics.size)

        collectorJob.cancel()
    }

    @Test
    fun `honest manual flow allows drag in step 1, locks step 2, and gates gyro guide`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")

        vm.enterManualAlign()
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)

        // Step 1 drag rotates the manual map
        vm.onManualMapDrag(42.5)
        assertEquals(42.5, vm.uiState.value.manualMapAngleDeg, 1e-6)

        // Sensor heading ticks must NOT alter manual map angle
        vm.onHeadingReading(heading(210.0))
        assertEquals(42.5, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(42.5, vm.uiState.value.activeHeadingDeg, 1e-6)

        // Toggling gyro guide during Step 1 is ignored
        vm.toggleManualGyroGuide()
        assertFalse(vm.uiState.value.isManualGuideActive)

        // Confirm Step 1 -> moves to Step 2 with guide strictly OFF and map locked
        vm.confirmManualStep1()
        assertEquals(2, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)

        // Dragging in Step 2 must NOT change manualMapAngleDeg
        vm.onManualMapDrag(35.0)
        assertEquals(42.5, vm.uiState.value.manualMapAngleDeg, 1e-6)

        // Opting in to pure-gyro guide activates it and tracks relative turns from anchor
        vm.toggleManualGyroGuide()
        assertTrue(vm.uiState.value.isManualGuideActive)
        vm.onGameRotationAzimuth(100.0) // anchors 100° -> 42.5°
        assertEquals(42.5, vm.uiState.value.headingDeg, 1e-6)
        repeat(60) { vm.onGameRotationAzimuth(130.0) } // +30° turn -> 72.5°
        assertEquals(72.5, vm.uiState.value.headingDeg, 0.2)

        // Dragging while guide active is still blocked
        vm.onManualMapDrag(50.0)
        assertEquals(42.5, vm.uiState.value.manualMapAngleDeg, 1e-6)

        // Stop guide
        vm.toggleManualGyroGuide()
        assertFalse(vm.uiState.value.isManualGuideActive)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(42.5, vm.uiState.value.activeHeadingDeg, 1e-6)
    }

    @Test
    fun `no gyroscope strictly blocks activating manual gyro guide`() {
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

        assertEquals(2, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)
    }

    @Test
    fun `help sheet opens and closes cleanly`() {
        val vm = createVm(FakeSensorSource())
        assertFalse(vm.uiState.value.isHelpSheetOpen)

        vm.openHelp()
        assertTrue(vm.uiState.value.isHelpSheetOpen)

        vm.closeHelp()
        assertFalse(vm.uiState.value.isHelpSheetOpen)
    }

    @Test
    fun `tilted phone suppresses alignment and back to auto restores auto-rotate`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        val qibla = (vm.uiState.value.bearingResult as QiblaBearingResult.Bearing).degreesFromTrueNorth

        driveHeadingUntilSettled(vm, qibla)
        assertTrue(vm.uiState.value.isAligned)

        // Tilting phone clears alignment immediately
        vm.onHeadingReading(heading(qibla, tilted = true))
        assertTrue(vm.uiState.value.isTooTilted)
        assertFalse(vm.uiState.value.isAligned)

        // Manual override -> back to auto-rotate
        vm.enterManualAlign()
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        vm.onBackToAutoRotate()
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)
    }

    @Test
    fun `magnetic jam drops auto-rotate to manual map gracefully after sustained samples`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)

        val jammed = MagneticHealthReport(
            health = MagneticHealth.JAMMED,
            measuredMicroTesla = 95.0,
            expectedMicroTesla = 43.0,
            inclinationErrorDeg = 20.0,
            fieldVarianceMicroTesla = 8.0,
            gyroMagMismatchDeg = null,
            reasons = listOf("High field"),
        )

        // Short transient JAMMED bursts must NOT kick the user out of AUTO_ROTATE_MAP.
        repeat(QiblaViewModel.SUSTAINED_JAMMED_SAMPLE_COUNT - 1) {
            vm.onMagneticHealthReport(jammed)
        }
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.wasAutoDroppedForInterference)

        // Sustained JAMMED drops once to MANUAL_MAP cleanly.
        vm.onMagneticHealthReport(jammed)
        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.magneticHealth)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)
        assertTrue(vm.uiState.value.wasAutoDroppedForInterference)
    }

    @Test
    fun `caution health stays in auto rotate without thrashing`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)

        val caution = MagneticHealthReport(
            health = MagneticHealth.CAUTION,
            measuredMicroTesla = 35.0,
            expectedMicroTesla = 43.0,
            inclinationErrorDeg = 12.0,
            fieldVarianceMicroTesla = 2.0,
            gyroMagMismatchDeg = null,
            reasons = listOf("Field deviation"),
        )
        repeat(30) { vm.onMagneticHealthReport(caution) }
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertEquals(MagneticHealth.CAUTION, vm.uiState.value.magneticHealth)
        assertFalse(vm.uiState.value.wasAutoDroppedForInterference)
    }

    @Test
    fun `sustained jammed triggers drop by elapsed monotonic time`() {
        var now = 10_000L
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { now },
        )
        vm.setLocation(cairo, "Cairo")
        val jammed = MagneticHealthReport(
            health = MagneticHealth.JAMMED,
            measuredMicroTesla = 30.25,
            expectedMicroTesla = 43.8,
            inclinationErrorDeg = 34.0,
            fieldVarianceMicroTesla = 0.4,
            gyroMagMismatchDeg = null,
            reasons = listOf("Field", "Dip"),
        )
        vm.onMagneticHealthReport(jammed)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)

        now += QiblaViewModel.SUSTAINED_JAMMED_MS - 1L
        vm.onMagneticHealthReport(jammed)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)

        now += 1L
        vm.onMagneticHealthReport(jammed)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.wasAutoDroppedForInterference)
    }

    @Test
    fun `back to auto rotate while jammed emits feedback banner and preserves step 2`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        val jammed = MagneticHealthReport(
            health = MagneticHealth.JAMMED,
            measuredMicroTesla = 30.25,
            expectedMicroTesla = 43.8,
            inclinationErrorDeg = 34.0,
            fieldVarianceMicroTesla = 0.4,
            gyroMagMismatchDeg = null,
            reasons = listOf("Field"),
        )
        repeat(QiblaViewModel.SUSTAINED_JAMMED_SAMPLE_COUNT) { vm.onMagneticHealthReport(jammed) }
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)

        vm.onManualMapDrag(42.0)
        vm.confirmManualStep1()
        assertEquals(2, vm.uiState.value.manualStep)
        assertEquals(42.0, vm.uiState.value.manualMapAngleDeg, 1e-6)

        vm.onBackToAutoRotate()
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(2, vm.uiState.value.manualStep)
        assertEquals(42.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(QiblaFeedbackBanner.INTERFERENCE_STILL_NEARBY, vm.uiState.value.feedbackBanner)
    }

    @Test
    fun `debug force auto rotate overrides jammed and recovers immediately`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        val jammed = MagneticHealthReport(
            health = MagneticHealth.JAMMED,
            measuredMicroTesla = 30.25,
            expectedMicroTesla = 43.8,
            inclinationErrorDeg = 34.0,
            fieldVarianceMicroTesla = 0.4,
            gyroMagMismatchDeg = null,
            reasons = listOf("Field"),
        )
        repeat(QiblaViewModel.SUSTAINED_JAMMED_SAMPLE_COUNT) { vm.onMagneticHealthReport(jammed) }
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)

        vm.setDebugForceAutoRotate(true)
        assertTrue(vm.uiState.value.debugForceAutoRotate)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.wasAutoDroppedForInterference)

        // Further JAMMED reports stay in AUTO_ROTATE_MAP while forced.
        repeat(30) { vm.onMagneticHealthReport(jammed) }
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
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

        vm.onHeadingReading(readingWithPitch(56.0))
        assertFalse(vm.uiState.value.isTooTilted)
        vm.onHeadingReading(readingWithPitch(59.0))
        assertTrue(vm.uiState.value.isTooTilted)
        vm.onHeadingReading(readingWithPitch(50.0))
        assertTrue(vm.uiState.value.isTooTilted)
        vm.onHeadingReading(readingWithPitch(47.0))
        assertFalse(vm.uiState.value.isTooTilted)
        assertEquals(HeadingProviderType.GEOMAGNETIC_ROTATION_VECTOR, vm.uiState.value.debugTelemetry.provider)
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

        // User faces 100° (too far left/north) -> arrow points +36° clockwise (turn right)
        driveHeadingUntilSettled(vm, 100.0, steps = 80)
        assertEquals(100.0, vm.uiState.value.activeHeadingDeg, 0.1)
        assertEquals(qibla - 100.0, vm.uiState.value.relativeArrowDeg!!, 0.15)
        assertTrue(vm.uiState.value.relativeArrowDeg!! > 0.0)

        // User faces 170° (too far right/south) -> arrow points -34° CCW (turn left)
        driveHeadingUntilSettled(vm, 170.0, steps = 80)
        assertEquals(qibla - 170.0, vm.uiState.value.relativeArrowDeg!!, 0.15)
        assertTrue(vm.uiState.value.relativeArrowDeg!! < 0.0)

        // Enter manual mode starting at 0° (North up)
        vm.enterManualAlign()
        vm.onManualMapDrag(-vm.uiState.value.manualMapAngleDeg)
        assertEquals(0.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        val initialArrow = vm.uiState.value.relativeArrowDeg!!
        assertEquals(qibla, initialArrow, 0.1)

        // Finger drags clockwise 90° (12 -> 3 o'clock): screen calls onManualMapDrag(-90.0)
        vm.onManualMapDrag(-90.0)
        assertEquals(270.0, vm.uiState.value.manualMapAngleDeg, 1e-6)
        assertEquals(270.0, vm.uiState.value.activeHeadingDeg, 1e-6)
        // Arrow moved +90° clockwise with the map: (qibla + 90) wrapped to (-180, 180]
        val expectedArrow = com.islamnotify.qibla.domain.math.AngleMath
            .normalizeSignedDegrees(initialArrow + 90.0)
        assertEquals(expectedArrow, vm.uiState.value.relativeArrowDeg!!, 1e-6)
    }

    @Test
    fun `deferred gyro anchoring waits for first sample without jumping to zero`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        vm.enterManualAlign()
        vm.onManualMapDrag(45.0)
        val lockedAngle = vm.uiState.value.manualMapAngleDeg
        assertEquals(45.0, lockedAngle, 1e-6)

        vm.confirmManualStep1()
        // Tap "Guide me to turn" BEFORE any game-rotation sample arrives
        vm.toggleManualGyroGuide()
        assertTrue(vm.uiState.value.isManualGuideActive)
        assertEquals(45.0, vm.uiState.value.headingDeg, 1e-6)

        // First gyro sample arrives at 210° -> anchors 210° -> 45° (must NOT jump!)
        vm.onGameRotationAzimuth(210.0)
        assertEquals(45.0, vm.uiState.value.headingDeg, 1e-6)

        // Turning +30° clockwise across 360° wrap (210° -> 240°) moves heading to 75°
        repeat(80) { vm.onGameRotationAzimuth(240.0) }
        assertEquals(75.0, vm.uiState.value.headingDeg, 0.2)

        // Crossing 0°/360° backward (240° -> 180° = -30° from anchor 210°) moves heading to 15°
        repeat(80) { vm.onGameRotationAzimuth(180.0) }
        assertEquals(15.0, vm.uiState.value.headingDeg, 0.2)
    }

    @Test
    fun `collectSensors restart clears stale gyro sample before re-anchoring`() = runBlocking {
        val gyroFlow = MutableSharedFlow<Double>(extraBufferCapacity = 2)
        val vm = createVm(FakeSensorSource(gameRotations = gyroFlow))
        vm.setLocation(cairo, "Cairo")

        // First lifecycle session receives an old gyro azimuth at 10°
        val job1 = launch { vm.collectSensors() }
        withTimeout(1_000L) { gyroFlow.subscriptionCount.first { it > 0 } }
        gyroFlow.tryEmit(10.0)
        kotlinx.coroutines.yield()
        job1.cancel()

        // Second lifecycle session restarts; stale 10° must be ignored when activating guide
        val job2 = launch { vm.collectSensors() }
        withTimeout(1_000L) { gyroFlow.subscriptionCount.first { it > 0 } }

        vm.enterManualAlign()
        vm.onManualMapDrag(60.0)
        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()
        assertEquals(60.0, vm.uiState.value.headingDeg, 1e-6)

        // New first sample arrives at 190° -> must anchor 190° -> 60° (NOT delta +180° from stale 10°!)
        gyroFlow.tryEmit(190.0)
        withTimeout(1_000L) { vm.uiState.first { it.isManualGuideActive } }
        kotlinx.coroutines.yield()
        assertEquals(60.0, vm.uiState.value.headingDeg, 1e-6)

        job2.cancel()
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

        // Face London's Qibla bearing while still set to Cairo (not aligned to Cairo's ~136°)
        driveHeadingUntilSettled(vm, londonBearing.degreesFromTrueNorth, steps = 80)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(0, haptics.size)

        // Switching city to London aligns without any spurious buzz because user didn't turn
        vm.setLocation(london, "London")
        kotlinx.coroutines.yield()
        assertEquals(london, source.lastUpdatedPoint)
        assertEquals(londonBearing.degreesFromTrueNorth, vm.uiState.value.qiblaBearingDeg!!, 1e-6)
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(0, haptics.size)

        job.cancel()
    }

    @Test
    fun `auto drop from sustained magnetic jam stays sticky until user taps back to auto rotate`() = runBlocking {
        var now = 1_000L
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { now },
        )
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        kotlinx.coroutines.yield()

        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!
        driveHeadingUntilSettled(vm, qibla, steps = 60)
        haptics.clear()

        val jammedReport = MagneticHealthReport(
            health = MagneticHealth.JAMMED,
            measuredMicroTesla = 95.0,
            expectedMicroTesla = 43.0,
            inclinationErrorDeg = 20.0,
            fieldVarianceMicroTesla = 8.0,
            gyroMagMismatchDeg = null,
            reasons = listOf("High field"),
        )
        val cleanReport = MagneticHealthReport(
            health = MagneticHealth.CLEAN,
            measuredMicroTesla = 43.0,
            expectedMicroTesla = 43.0,
            inclinationErrorDeg = 0.0,
            fieldVarianceMicroTesla = 0.5,
            gyroMagMismatchDeg = 1.0,
            reasons = emptyList(),
        )

        // Sustained jam drops auto-rotate to manual Step 1 and sets sticky flag
        repeat(QiblaViewModel.SUSTAINED_JAMMED_SAMPLE_COUNT) { vm.onMagneticHealthReport(jammedReport) }
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.wasAutoDroppedForInterference)

        // CLEAN recovery must NOT auto-bounce back to AUTO_ROTATE_MAP!
        vm.onMagneticHealthReport(cleanReport)
        now += QiblaViewModel.HEALTH_RECOVERY_HOLD_MS + 100L
        vm.onMagneticHealthReport(cleanReport)
        assertEquals(MagneticHealth.CLEAN, vm.uiState.value.magneticHealth)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)

        // User explicitly taps Back to auto-rotate -> cleanly restores AUTO_ROTATE_MAP
        vm.onBackToAutoRotate()
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.wasAutoDroppedForInterference)
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)

        job.cancel()
    }

    @Test
    fun `onBackToAutoRotate resets manual guide, step, and gyro tracker`() {
        val vm = createVm(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")

        vm.enterManualAlign()
        vm.onManualMapDrag(30.0)
        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()
        vm.onGameRotationAzimuth(100.0)
        assertTrue(vm.uiState.value.isManualGuideActive)

        vm.onBackToAutoRotate()
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)

        // Re-entering manual mode + gyro guide must NOT reuse old anchor
        vm.enterManualAlign()
        vm.onManualMapDrag(120.0)
        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()
        assertEquals(vm.uiState.value.manualMapAngleDeg, vm.uiState.value.headingDeg, 1e-6)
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
        vm.confirmPinnedLocation()

        assertFalse(vm.uiState.value.isPanPinOpen)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)
        // Physical WMM location stays on the device GPS (Cairo) while Qibla bearing moves to Alexandria.
        assertEquals(cairo, source.lastUpdatedPoint)
        assertEquals(true, source.lastFopLocationAvailable)
        assertEquals(1, locationRepo.savedPins.size)
        assertEquals(alexandria, locationRepo.savedPins.first().first)

        val alexBearing = vm.uiState.value.qiblaBearingDeg!!
        val expectedAlexBearing = (
            com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(alexandria)
                as QiblaBearingResult.Bearing
            ).degreesFromTrueNorth
        assertEquals(expectedAlexBearing, alexBearing, 1e-6)
        assertTrue("Bearing should differ from Cairo", kotlin.math.abs(alexBearing - cairoBearing) > 0.1)

        // Subsequent drifted indoor GPS fix must update gpsFix ONLY, never snapping selectedLocation away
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
        vm.confirmPinnedLocation()
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)

        vm.recenterOnGps()
        assertFalse(vm.uiState.value.locationState.isLocationManuallyPinned)
        assertEquals(giza, vm.uiState.value.locationState.selectedLocation)
        assertEquals(giza, source.lastUpdatedPoint)
        assertEquals(1, locationRepo.savedGps.size)
        assertEquals(giza to null, locationRepo.savedGps.single())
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
        val searchRepo = FakeSearchRepository { listOf(alexResult) }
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

        // Still in PAN_PIN so user can fine-tune to exact roof before confirming
        assertEquals(QiblaMode.PAN_PIN, vm.uiState.value.mode)
        assertTrue(vm.uiState.value.isPanPinOpen)
        assertEquals(alexandria, vm.uiState.value.pendingPinLocation)
        assertEquals("Alexandria", vm.uiState.value.pendingPinLabel)
        assertTrue(vm.uiState.value.panPinCameraMoveToken > tokenBeforeSelect)
        assertTrue(vm.uiState.value.searchResults.isEmpty())
        assertTrue(locationRepo.savedPins.isEmpty())

        // Fine-tune slightly by ~50m (label retained) then confirm
        val rooftop = GeoPoint(alexandria.latitude + 0.0005, alexandria.longitude + 0.0004)
        vm.onPanPinCameraTargetChanged(rooftop)
        assertEquals("Alexandria", vm.uiState.value.pendingPinLabel)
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

        // Drifted GPS arriving after cold start must NOT override the restored manual pin
        vm.onGpsFix(LocationFix(giza, accuracyMeters = 55f))
        assertEquals(alexandria, vm.uiState.value.locationState.selectedLocation)
        assertTrue(vm.uiState.value.locationState.isLocationManuallyPinned)
    }

    @Test
    fun `weak gps hint appears only in pan pin with fine permission when fix accuracy exceeds 25m`() {
        val vm = createVm()
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 60f), hasFineLocationPermission = true)
        assertFalse(vm.uiState.value.showWeakGpsHintInPanPin)
        assertFalse(vm.uiState.value.showApproximateLocationHintInPanPin)

        vm.openPanPin()
        assertTrue(vm.uiState.value.showWeakGpsHintInPanPin)
        assertFalse(vm.uiState.value.showApproximateLocationHintInPanPin)

        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 10f), hasFineLocationPermission = true)
        assertFalse(vm.uiState.value.showWeakGpsHintInPanPin)
        assertFalse(vm.uiState.value.showApproximateLocationHintInPanPin)

        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 1200f), hasFineLocationPermission = false)
        assertFalse(vm.uiState.value.showWeakGpsHintInPanPin)
        assertTrue(vm.uiState.value.showApproximateLocationHintInPanPin)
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
    fun `remote pin without GPS keeps isFopLocationAvailable false and separates WMM from bearing`() {
        val london = GeoPoint(latitude = 51.5074, longitude = -0.1278)
        val source = FakeSensorSource()
        val vm = createVm(sensorSource = source)

        // Manual remote pin with NO GPS fix -> FOP must NOT be assumed to have device location
        vm.setLocation(london, label = "London", isManuallyPinned = true)
        assertEquals(false, source.lastFopLocationAvailable)
        assertEquals(london, source.lastUpdatedPoint)

        // Device GPS arrives in Cairo while London stays pinned:
        // - Qibla bearing stays London
        // - Physical WMM location + FOP flag reflect Cairo GPS!
        val londonBearing = (
            com.islamnotify.qibla.domain.math.QiblaCalculator.calculate(london)
                as QiblaBearingResult.Bearing
            ).degreesFromTrueNorth
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 10f), label = "Cairo")
        assertEquals(true, source.lastFopLocationAvailable)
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
        val londonShadow = vm.uiState.value.shadowGuidance

        vm.setLocation(cairo, label = "Cairo", isManuallyPinned = false)
        assertEquals(london, vm.uiState.value.locationState.selectedLocation)
        assertEquals("London", vm.uiState.value.locationLabel)
        assertEquals(londonBearing, vm.uiState.value.bearingResult)
        assertEquals(londonShadow, vm.uiState.value.shadowGuidance)
        assertEquals(cairo, vm.uiState.value.locationState.gpsFix?.point)
        assertEquals(cairo, source.lastUpdatedPoint)
        assertEquals(true, source.lastFopLocationAvailable)
    }

    @Test
    fun `transient UNAVAILABLE magnetic report never overwrites hardware hasMagnetometer`() {
        val vm = createVm()
        vm.setLocation(cairo, "Cairo")
        assertTrue(vm.uiState.value.hasMagnetometer)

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
        assertEquals(MagneticHealth.UNAVAILABLE, vm.uiState.value.magneticHealth)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)

        // Next clean sample restores AUTO_ROTATE_MAP seamlessly
        vm.onMagneticHealthReport(
            MagneticHealthReport(
                health = MagneticHealth.CLEAN,
                measuredMicroTesla = 43.0,
                expectedMicroTesla = 43.0,
                inclinationErrorDeg = 0.0,
                fieldVarianceMicroTesla = 0.2,
                gyroMagMismatchDeg = null,
                reasons = emptyList(),
            ),
        )
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
    }

    @Test
    fun `onBackToAutoRotate while jammed does not bounce Step 2 back to Step 1`() {
        val vm = createVm()
        vm.setLocation(cairo, "Cairo")
        val jammed = MagneticHealthReport(
            health = MagneticHealth.JAMMED,
            measuredMicroTesla = 95.0,
            expectedMicroTesla = 43.0,
            inclinationErrorDeg = 20.0,
            fieldVarianceMicroTesla = 8.0,
            gyroMagMismatchDeg = null,
            reasons = listOf("Jammed"),
        )
        repeat(QiblaViewModel.SUSTAINED_JAMMED_SAMPLE_COUNT) {
            vm.onMagneticHealthReport(jammed)
        }
        vm.confirmManualStep1()
        assertEquals(2, vm.uiState.value.manualStep)

        vm.onBackToAutoRotate()
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(2, vm.uiState.value.manualStep)
        assertEquals(QiblaFeedbackBanner.INTERFERENCE_STILL_NEARBY, vm.uiState.value.feedbackBanner)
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

        // Tiny jitter (< 0.2°) must not trigger duplicate UI emission
        repeat(10) { vm.onHeadingReading(heading(qibla + 9.05)) }
        assertEquals(afterFirst, emissions.size)

        // Small step from 9.0° -> 7.5° MUST still converge internally and cross 8.0° alignment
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
            locationState = QiblaLocationState(selectedLocation = com.islamnotify.qibla.domain.math.QiblaCalculator.KAABA),
            bearingResult = QiblaBearingResult.AtKaaba,
        )
        assertEquals(TurnCueKind.AT_KAABA, resolveTurnCue(atKaabaState))

        val antipodalState = QiblaUiState(
            locationState = QiblaLocationState(selectedLocation = com.islamnotify.qibla.domain.math.QiblaCalculator.KAABA_ANTIPODE),
            bearingResult = QiblaBearingResult.Antipodal,
        )
        assertEquals(TurnCueKind.ANTIPODAL, resolveTurnCue(antipodalState))

        val nullArrowState = QiblaUiState(
            locationState = QiblaLocationState(selectedLocation = cairo),
            bearingResult = null,
        )
        assertEquals(TurnCueKind.COMPASS_UNAVAILABLE, resolveTurnCue(nullArrowState))
    }
}
