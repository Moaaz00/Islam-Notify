package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.map.MapLayerStyle
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingProviderType
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

        override fun capabilities(): DeviceSensorCapabilities = caps

        override fun updateLocation(point: GeoPoint?) {
            lastUpdatedPoint = point
        }

        override fun headingReadings(): Flow<HeadingReading> = headings
        override fun magneticHealthReports(): Flow<MagneticHealthReport> = healths
        override fun gameRotationAzimuthDegrees(): Flow<Double> = gameRotations
    }

    private val cairo = GeoPoint(latitude = 30.0444, longitude = 31.2357)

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
        val vm = QiblaViewModel(FakeSensorSource())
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
        val vm = QiblaViewModel(FakeSensorSource())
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
        val vm = QiblaViewModel(FakeSensorSource())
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
        val vm = QiblaViewModel(noGyroSource)
        assertFalse(vm.uiState.value.hasRealGyroscope)

        vm.enterManualAlign()
        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()

        assertEquals(2, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)
    }

    @Test
    fun `toggleSatelliteLayer switches between street vector and online-only satellite`() {
        val vm = QiblaViewModel(FakeSensorSource())
        assertEquals(MapLayerStyle.STREET_VECTOR, vm.uiState.value.mapLayerStyle)

        vm.toggleSatelliteLayer()
        assertEquals(MapLayerStyle.SATELLITE_ONLINE_ONLY, vm.uiState.value.mapLayerStyle)

        vm.toggleSatelliteLayer()
        assertEquals(MapLayerStyle.STREET_VECTOR, vm.uiState.value.mapLayerStyle)
    }

    @Test
    fun `help sheet opens and closes cleanly`() {
        val vm = QiblaViewModel(FakeSensorSource())
        assertFalse(vm.uiState.value.isHelpSheetOpen)

        vm.openHelp()
        assertTrue(vm.uiState.value.isHelpSheetOpen)

        vm.closeHelp()
        assertFalse(vm.uiState.value.isHelpSheetOpen)
    }

    @Test
    fun `tilted phone suppresses alignment and back to auto restores auto-rotate`() {
        val vm = QiblaViewModel(FakeSensorSource())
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
    fun `magnetic jam drops auto-rotate to manual map gracefully`() {
        val vm = QiblaViewModel(FakeSensorSource())
        vm.setLocation(cairo, "Cairo")
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)

        vm.onMagneticHealthReport(
            MagneticHealthReport(
                health = MagneticHealth.JAMMED,
                measuredMicroTesla = 95.0,
                expectedMicroTesla = 43.0,
                inclinationErrorDeg = 20.0,
                fieldVarianceMicroTesla = 8.0,
                gyroMagMismatchDeg = null,
                reasons = listOf("High field"),
            ),
        )

        assertEquals(MagneticHealth.JAMMED, vm.uiState.value.magneticHealth)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)
    }

    @Test
    fun `collectSensors ingests flows and stops cleanly when cancelled`() = runBlocking {
        val headingFlow = MutableSharedFlow<HeadingReading>(extraBufferCapacity = 2)
        val vm = QiblaViewModel(FakeSensorSource(headings = headingFlow))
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
        val vm = QiblaViewModel(FakeSensorSource())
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
        val vm = QiblaViewModel(FakeSensorSource())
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
        val vm = QiblaViewModel(FakeSensorSource(gameRotations = gyroFlow))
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
        val vm = QiblaViewModel(source)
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
    fun `magnetic recovery resets manual step and guide state cleanly without spurious haptic`() = runBlocking {
        val vm = QiblaViewModel(FakeSensorSource())
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        kotlinx.coroutines.yield()

        vm.setLocation(cairo, "Cairo")
        val qibla = vm.uiState.value.qiblaBearingDeg!!
        driveHeadingUntilSettled(vm, qibla, steps = 60)
        haptics.clear()

        // Jam drops auto-rotate to manual
        vm.onMagneticHealthReport(
            MagneticHealthReport(
                health = MagneticHealth.JAMMED,
                measuredMicroTesla = 95.0,
                expectedMicroTesla = 43.0,
                inclinationErrorDeg = 20.0,
                fieldVarianceMicroTesla = 8.0,
                gyroMagMismatchDeg = null,
                reasons = listOf("High field"),
            ),
        )
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)

        // User advances to Step 2 and enables gyro guide
        vm.confirmManualStep1()
        vm.toggleManualGyroGuide()
        kotlinx.coroutines.yield()
        assertEquals(2, vm.uiState.value.manualStep)
        assertTrue(vm.uiState.value.isManualGuideActive)
        val hapticsBeforeRecovery = haptics.size

        // Magnetometer recovers -> returns cleanly to AUTO_ROTATE_MAP with manual state reset
        vm.onMagneticHealthReport(
            MagneticHealthReport(
                health = MagneticHealth.CLEAN,
                measuredMicroTesla = 43.0,
                expectedMicroTesla = 43.0,
                inclinationErrorDeg = 0.0,
                fieldVarianceMicroTesla = 0.5,
                gyroMagMismatchDeg = 1.0,
                reasons = emptyList(),
            ),
        )
        kotlinx.coroutines.yield()
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vm.uiState.value.mode)
        assertEquals(1, vm.uiState.value.manualStep)
        assertFalse(vm.uiState.value.isManualGuideActive)
        assertEquals(hapticsBeforeRecovery, haptics.size)

        job.cancel()
    }

    @Test
    fun `onBackToAutoRotate resets manual guide, step, and gyro tracker`() {
        val vm = QiblaViewModel(FakeSensorSource())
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
}
