package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.PersistedQiblaLocation
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.math.SolarCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.ShadowGuidance
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingAccuracy
import com.islamnotify.qibla.domain.sensor.HeadingProviderType
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaFallbackTest {

    private class FakeSensorSource(
        private val caps: DeviceSensorCapabilities = DeviceSensorCapabilities(
            hasMagnetometer = true,
            hasUncalibratedMagnetometer = true,
            hasRealGyroscope = true,
            hasRotationVector = true,
            hasGeomagneticRotationVector = true,
            hasAccelerometer = true,
        ),
    ) : QiblaSensorSource {
        override fun capabilities(): DeviceSensorCapabilities = caps
        override fun updateLocation(point: GeoPoint?) = Unit
        override fun headingReadings(): Flow<HeadingReading> = emptyFlow()
        override fun magneticHealthReports(): Flow<MagneticHealthReport> = emptyFlow()
        override fun gameRotationAzimuthDegrees(): Flow<Double> = emptyFlow()
    }

    private class FakeLocationRepository : QiblaLocationRepository {
        override val persistedLocation: Flow<PersistedQiblaLocation> = MutableStateFlow(PersistedQiblaLocation())
        override val state: Flow<QiblaLocationState> = MutableStateFlow(QiblaLocationState())
        override suspend fun savePinnedLocation(point: GeoPoint, label: String?) = Unit
        override suspend fun saveGpsSelection(point: GeoPoint, label: String?) = Unit
        override suspend fun clearManualPin() = Unit
    }

    private class FakeSearchRepository : QiblaLocationSearchRepository {
        override suspend fun search(query: String): List<QiblaSearchResult> = emptyList()
    }

    private val cairo = GeoPoint(latitude = 30.0444, longitude = 31.2357)
    private fun utc(iso: String): Long = Instant.parse(iso).toEpochMilli()

    private fun createVm(
        nowMillis: Long,
        hasMagnetometer: Boolean = true,
        elapsedMillis: () -> Long = { nowMillis },
    ): QiblaViewModel = QiblaViewModel(
        sensorSource = FakeSensorSource(
            DeviceSensorCapabilities(
                hasMagnetometer = hasMagnetometer,
                hasUncalibratedMagnetometer = hasMagnetometer,
                hasRealGyroscope = true,
                hasRotationVector = hasMagnetometer,
                hasGeomagneticRotationVector = hasMagnetometer,
                hasAccelerometer = true,
            ),
        ),
        locationRepository = FakeLocationRepository(),
        searchRepository = FakeSearchRepository(),
        overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        clockMillis = { nowMillis },
        elapsedMillis = elapsedMillis,
    )

    private fun heading(
        deg: Double,
        conservativeErrorDeg: Double? = null,
        tilted: Boolean = false,
    ): HeadingReading = HeadingReading(
        trueNorthHeadingDeg = deg,
        conservativeErrorDeg = conservativeErrorDeg,
        provider = if (conservativeErrorDeg != null) {
            HeadingProviderType.FUSED_ORIENTATION_PROVIDER
        } else {
            HeadingProviderType.ROTATION_VECTOR
        },
        isTrueNorthCorrected = true,
        pitchDeg = 0.0,
        rollDeg = 0.0,
        isTooTilted = tilted,
        timestampNanos = 1L,
    )

    private fun healthReport(health: MagneticHealth): MagneticHealthReport = MagneticHealthReport(
        health = health,
        measuredMicroTesla = 43.0,
        expectedMicroTesla = 43.0,
        inclinationErrorDeg = 0.0,
        fieldVarianceMicroTesla = 0.5,
        gyroMagMismatchDeg = null,
        reasons = emptyList(),
    )

    private fun driveHeadingUntilSettled(
        vm: QiblaViewModel,
        targetDeg: Double,
        conservativeErrorDeg: Double? = null,
        steps: Int = 60,
    ) {
        repeat(steps) { vm.onHeadingReading(heading(targetDeg, conservativeErrorDeg)) }
    }

    @Test
    fun `shadow guide angle math aligns top of phone strictly at Cairo Qibla across seasons`() {
        val cairoQibla = (QiblaCalculator.calculate(cairo) as QiblaBearingResult.Bearing).degreesFromTrueNorth
        assertEquals(136.1, cairoQibla, 0.5)

        val timestamps = listOf(
            "2026-06-21T05:00:00Z", // summer morning (sun ENE ~76°, shadow WSW ~256°)
            "2026-06-21T14:00:00Z", // summer afternoon (sun WNW ~278°, shadow E ~98°)
            "2026-12-21T06:00:00Z", // winter morning (sun SE, shadow NW)
            "2026-12-21T09:53:00Z", // winter solar noon (sun S ~180°, shadow N ~0°)
            "2026-12-21T13:30:00Z", // winter afternoon (sun SW, shadow NE)
        )

        for (iso in timestamps) {
            val guidance = SolarCalculator.computeShadowGuidance(cairo, utc(iso)) as ShadowGuidance.Usable
            val guideAngle = QiblaFallbackMath.shadowGuideAngleDeg(cairoQibla, guidance.shadowAzimuthDegrees)
            val sunAngle = QiblaFallbackMath.sunIconAngleDeg(cairoQibla, guidance.sunAzimuthDegrees)

            // Proof: when the user rotates the flat phone until the drawn gray line (at guideAngle
            // relative to screen top) overlaps the real cast shadow (at shadowAzimuthDegrees),
            // phoneTopWorldAzimuth = shadowAzimuthDegrees - guideAngle must equal cairoQibla!
            val phoneTopAzimuth = AngleMath.normalizeDegrees(guidance.shadowAzimuthDegrees - guideAngle)
            assertEquals(
                "Phone top must point straight at Qibla for $iso",
                cairoQibla,
                phoneTopAzimuth,
                1e-9,
            )

            // Sun icon must sit strictly 180° opposite the drawn shadow guide line
            assertEquals(
                "Sun icon must be opposite shadow line for $iso",
                180.0,
                kotlin.math.abs(AngleMath.shortestAngleDelta(guideAngle, sunAngle)),
                1e-9,
            )
        }
    }

    @Test
    fun `offline summer morning Cairo selects SHADOW_MATCH with top arrow pointing straight up`() {
        val morningMillis = utc("2026-06-21T05:00:00Z")
        val vm = createVm(nowMillis = morningMillis)
        vm.setLocation(cairo, "Cairo")
        vm.setHasMapTilesOrInternet(false)

        val state = vm.uiState.value
        assertEquals(QiblaMode.SHADOW_MATCH, state.mode)
        assertTrue(state.isSunUsable)
        assertFalse(state.isSunTooHigh)
        assertFalse(state.isAligned)
        assertEquals("Qibla arrow points straight UP in Shadow Match", 0.0, state.relativeArrowDeg!!, 1e-6)

        // Summer morning shadow in Cairo (~256°) relative to Qibla (~136°) is ~+120° clockwise
        assertEquals(120.0, state.shadowGuideAngleDeg!!, 2.0)
        // Sun (~76°) relative to Qibla (~136°) is ~-60° counter-clockwise
        assertEquals(-60.0, state.sunIconAngleDeg!!, 2.0)
    }

    @Test
    fun `SunBelowHorizon prevents SHADOW_MATCH on initial offline start and never hijacks mid-session`() {
        val morningMillis = utc("2026-06-21T05:00:00Z")
        val nightMillis = utc("2026-06-21T22:00:00Z")

        // Starting offline at night selects HONEST_COMPASS
        val vmNight = createVm(nowMillis = nightMillis)
        vmNight.setLocation(cairo, "Cairo")
        vmNight.setHasMapTilesOrInternet(false)
        assertEquals(ShadowGuidance.SunBelowHorizon, vmNight.uiState.value.shadowGuidance)
        assertFalse(vmNight.uiState.value.isSunUsable)
        assertEquals(QiblaMode.HONEST_COMPASS, vmNight.uiState.value.mode)
        assertNull(vmNight.uiState.value.shadowGuideAngleDeg)

        // Mid-session sunset while already on SHADOW_MATCH keeps mode stable (never hijacks)
        val vmDay = createVm(nowMillis = morningMillis)
        vmDay.setLocation(cairo, "Cairo")
        vmDay.setHasMapTilesOrInternet(false)
        assertEquals(QiblaMode.SHADOW_MATCH, vmDay.uiState.value.mode)
        vmDay.refreshShadowGuidance(nightMillis)
        assertEquals(ShadowGuidance.SunBelowHorizon, vmDay.uiState.value.shadowGuidance)
        assertFalse(vmDay.uiState.value.isSunUsable)
        assertEquals(QiblaMode.SHADOW_MATCH, vmDay.uiState.value.mode)
        assertNull(vmDay.uiState.value.shadowGuideAngleDeg)
    }

    @Test
    fun `SunTooHighOverhead sets warning state and avoids bogus shadow line`() {
        val overheadNoonMillis = utc("2026-06-21T09:57:00Z")
        val vm = createVm(nowMillis = overheadNoonMillis)
        vm.setLocation(cairo, "Cairo")
        vm.setHasMapTilesOrInternet(false)

        val state = vm.uiState.value
        assertTrue(state.shadowGuidance is ShadowGuidance.SunTooHighOverhead)
        assertTrue(state.isSunTooHigh)
        assertFalse(state.isSunUsable)
        assertEquals(QiblaMode.HONEST_COMPASS, state.mode)
        assertNull(state.shadowGuideAngleDeg)
    }

    @Test
    fun `missing location keeps isSunUsable false and never shows SHADOW_MATCH`() {
        val daytimeMillis = utc("2026-06-21T05:00:00Z")
        val vm = createVm(nowMillis = daytimeMillis)
        vm.setHasMapTilesOrInternet(false)

        val state = vm.uiState.value
        assertNull(state.shadowGuidance)
        assertFalse(state.isSunUsable)
        assertEquals(QiblaMode.HONEST_COMPASS, state.mode)
    }

    @Test
    fun `HONEST_COMPASS never sets isAligned or emits haptic when CAUTION or JAMMED`() = runBlocking {
        val nightMillis = utc("2026-06-21T22:00:00Z")
        val vm = createVm(nowMillis = nightMillis)
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        yield()

        vm.setLocation(cairo, "Cairo")
        vm.setHasMapTilesOrInternet(false)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)

        val qibla = vm.uiState.value.qiblaBearingDeg!!

        // Sustained CAUTION: even pointing dead-on at Qibla -> NEVER aligned, NO haptic
        repeat(QiblaViewModel.HEALTH_ESCALATION_SAMPLE_COUNT) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CAUTION))
        }
        driveHeadingUntilSettled(vm, qibla, conservativeErrorDeg = 20.0)
        yield()
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(0, haptics.size)
        assertEquals(QiblaFallbackMath.CAUTION_CONE_HALF_ANGLE_DEG, vm.uiState.value.confidenceConeHalfAngleDeg, 1e-4f)

        // Sustained JAMMED: keeps red arrow & wide terracotta cone visible, NEVER aligned, NO haptic
        repeat(QiblaViewModel.HEALTH_ESCALATION_SAMPLE_COUNT) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        }
        driveHeadingUntilSettled(vm, qibla, conservativeErrorDeg = 45.0)
        yield()
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(0, haptics.size)
        assertEquals(TurnCueKind.COMPASS_JAMMED, resolveTurnCue(vm.uiState.value))
        assertNotNull(vm.uiState.value.relativeArrowDeg)
        assertEquals(QiblaFallbackMath.JAMMED_CONE_HALF_ANGLE_DEG, vm.uiState.value.confidenceConeHalfAngleDeg, 1e-4f)

        job.cancel()
    }

    @Test
    fun `HONEST_COMPASS aligns and emits single haptic when CLEAN and within 8 degrees`() = runBlocking {
        val nightMillis = utc("2026-06-21T22:00:00Z")
        val vm = createVm(nowMillis = nightMillis)
        val haptics = mutableListOf<Unit>()
        val job = launch { vm.hapticEvents.collect { haptics.add(it) } }
        yield()

        vm.setLocation(cairo, "Cairo")
        vm.setHasMapTilesOrInternet(false)
        assertEquals(QiblaMode.HONEST_COMPASS, vm.uiState.value.mode)

        val qibla = vm.uiState.value.qiblaBearingDeg!!

        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        driveHeadingUntilSettled(vm, qibla + 40.0)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(0, haptics.size)

        // Within ±8° while CLEAN -> enters aligned and emits one haptic
        driveHeadingUntilSettled(vm, qibla + 6.0, conservativeErrorDeg = 1.0)
        yield()
        assertTrue(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)
        assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, vm.uiState.value.confidenceConeHalfAngleDeg, 1e-4f)

        // A suspect reading immediately revokes confirmation without a new haptic.
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CAUTION))
        yield()
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(TurnCueKind.COMPASS_CAUTION, resolveTurnCue(vm.uiState.value))

        // Sustained degradation to CAUTION clears alignment cleanly with no haptic
        repeat(QiblaViewModel.HEALTH_ESCALATION_SAMPLE_COUNT) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CAUTION))
        }
        yield()
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(1, haptics.size)

        job.cancel()
    }

    @Test
    fun `north bearing cannot align before corrected heading and magnetic samples arrive`() {
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"))
        vm.setLocation(QiblaCalculator.KAABA.copy(latitude = 20.0), isManuallyPinned = true)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(0.0, vm.uiState.value.qiblaBearingDeg!!, 1e-9)
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        assertNull(vm.uiState.value.relativeArrowDeg)
        assertFalse(vm.uiState.value.isAligned)

        vm.onHeadingReading(heading(0.0).copy(isTrueNorthCorrected = false))
        assertNull(vm.uiState.value.relativeArrowDeg)
        assertFalse(vm.uiState.value.isAligned)

        vm.onHeadingReading(heading(359.8))
        assertEquals(0.2, vm.uiState.value.relativeArrowDeg!!, 1e-9)
        assertTrue(vm.uiState.value.isAligned)

        vm.onHeadingReading(heading(18.0))
        assertFalse("Raw heading already left the alignment window", vm.uiState.value.isAligned)
    }

    @Test
    fun `stale rotation frames cannot restore an arrow after the display turns`() {
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"))
        vm.setLocation(cairo)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        val bearing = vm.uiState.value.qiblaBearingDeg!!
        val portraitReading = heading(bearing).copy(displayRotation = 0)
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(portraitReading)
        assertTrue(vm.uiState.value.isAligned)

        vm.updateDisplayRotation(2)
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(portraitReading)
        assertNull(vm.uiState.value.relativeArrowDeg)
        assertFalse(vm.uiState.value.isAligned)
        vm.onHeadingReading(heading(bearing + 180.0).copy(displayRotation = 2))
        assertEquals(180.0, vm.uiState.value.relativeArrowDeg!!, 1e-9)
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `returning from map alignment waits for a current Basic Compass heading`() {
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"))
        vm.setLocation(cairo)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        val bearing = vm.uiState.value.qiblaBearingDeg!!
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(bearing))
        assertTrue(vm.uiState.value.isAligned)

        vm.selectMethod(QiblaMode.MANUAL_MAP)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertNull(vm.uiState.value.relativeArrowDeg)
        assertFalse(vm.uiState.value.isAligned)

        vm.onHeadingReading(heading(bearing + 90.0))
        assertEquals(-90.0, vm.uiState.value.relativeArrowDeg!!, 1e-9)
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `heading uncertainty overrides clean field and keeps red arrow visible when unreliable`() {
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"))
        vm.setLocation(cairo)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        val bearing = vm.uiState.value.qiblaBearingDeg!!
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }

        vm.onHeadingReading(heading(bearing, conservativeErrorDeg = 18.0))
        assertEquals(TurnCueKind.COMPASS_CAUTION, resolveTurnCue(vm.uiState.value))
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)

        vm.dismissSuggestion()
        vm.onHeadingReading(heading(bearing).copy(accuracy = HeadingAccuracy.UNRELIABLE))
        assertEquals(TurnCueKind.COMPASS_JAMMED, resolveTurnCue(vm.uiState.value))
        assertNotNull(vm.uiState.value.relativeArrowDeg)
        assertEquals(QiblaFallbackMath.JAMMED_CONE_HALF_ANGLE_DEG, vm.uiState.value.confidenceConeHalfAngleDeg, 1e-4f)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, vm.uiState.value.suggestion)
    }

    @Test
    fun `single bad field sample shows jammed cone and nearby good samples do not flash green`() {
        var elapsed = 0L
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"), elapsedMillis = { elapsed })
        vm.setLocation(cairo)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        val bearing = vm.uiState.value.qiblaBearingDeg!!
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(bearing))
        assertTrue(vm.uiState.value.isAligned)

        elapsed += 20
        vm.onMagneticHealthReport(healthReport(MagneticHealth.JAMMED))
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(TurnCueKind.COMPASS_JAMMED, resolveTurnCue(vm.uiState.value))
        assertNotNull(vm.uiState.value.relativeArrowDeg)
        assertEquals(QiblaFallbackMath.JAMMED_CONE_HALF_ANGLE_DEG, vm.uiState.value.confidenceConeHalfAngleDeg, 1e-4f)
        elapsed += 100
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        vm.onHeadingReading(heading(bearing))
        assertFalse(vm.uiState.value.isAligned)
        assertNotNull(vm.uiState.value.relativeArrowDeg)

        elapsed += 400
        vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        vm.onHeadingReading(heading(bearing))
        assertTrue(vm.uiState.value.isAligned)

        vm.onMagneticHealthReport(healthReport(MagneticHealth.UNAVAILABLE))
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `a stopped magnetometer cannot leave a green arrow while heading samples continue`() {
        var elapsed = 0L
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"), elapsedMillis = { elapsed })
        vm.setLocation(cairo)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        val bearing = vm.uiState.value.qiblaBearingDeg!!
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(bearing))
        assertTrue(vm.uiState.value.isAligned)

        elapsed += 1_501
        vm.onHeadingReading(heading(bearing))
        assertNull(vm.uiState.value.relativeArrowDeg)
        assertFalse(vm.uiState.value.isAligned)
        assertEquals(TurnCueKind.COMPASS_WAITING, resolveTurnCue(vm.uiState.value))
    }

    @Test
    fun `leaving and re-entering sensor collection clears any old alignment`() = runBlocking {
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"))
        vm.setLocation(cairo)
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        val bearing = vm.uiState.value.qiblaBearingDeg!!
        val session = launch { vm.collectSensors() }
        yield()
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(bearing))
        assertTrue(vm.uiState.value.isAligned)

        session.cancelAndJoin()
        assertNull(vm.uiState.value.relativeArrowDeg)
        assertFalse(vm.uiState.value.isAligned)

        val resumed = launch { vm.collectSensors() }
        yield()
        vm.onHeadingReading(heading(bearing))
        assertNull(vm.uiState.value.relativeArrowDeg)
        resumed.cancelAndJoin()
    }

    @Test
    fun `near Kaaba a GPS uncertainty larger than target distance hides the arrow`() {
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"))
        val position = QiblaCalculator.KAABA.copy(latitude = QiblaCalculator.KAABA.latitude - 0.0001)
        vm.onGpsFix(LocationFix(position, accuracyMeters = 50f))
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(0.0))
        assertEquals(TurnCueKind.COMPASS_CAUTION, resolveTurnCue(vm.uiState.value))
        assertNull(vm.uiState.value.relativeArrowDeg)
        assertFalse(vm.uiState.value.isAligned)
    }

    @Test
    fun `manual pin is allowed in Basic Compass using device GPS for geomagnetic reference`() {
        val vm = createVm(nowMillis = utc("2026-06-21T22:00:00Z"))
        val london = GeoPoint(51.5074, -0.1278)
        vm.setLocation(london, isManuallyPinned = true)
        vm.onGpsFix(LocationFix(cairo, accuracyMeters = 20f))
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(cairo, vm.uiState.value.compassReferenceLocation)
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            vm.onMagneticHealthReport(healthReport(MagneticHealth.CLEAN))
        }
        vm.onHeadingReading(heading(vm.uiState.value.qiblaBearingDeg!!))
        assertNotEquals(TurnCueKind.COMPASS_LOCATION_NEEDED, resolveTurnCue(vm.uiState.value))
        assertNotNull(vm.uiState.value.relativeArrowDeg)
        assertEquals(0.0, vm.uiState.value.relativeArrowDeg!!, 1e-9)
    }

    @Test
    fun `missing magnetometer starts on MANUAL_MAP online and SHADOW_MATCH offline sunny`() {
        val daytimeMillis = utc("2026-06-21T05:00:00Z")
        val vm = createVm(nowMillis = daytimeMillis, hasMagnetometer = false)
        assertEquals(QiblaMode.MANUAL_MAP, vm.uiState.value.mode)
        vm.setLocation(cairo, "Cairo")
        vm.setHasMapTilesOrInternet(false)

        assertEquals(QiblaMode.SHADOW_MATCH, vm.uiState.value.mode)
        assertFalse(vm.uiState.value.hasMagnetometer)
        assertFalse(vm.uiState.value.isAligned)
        // Simple Compass and Live Compass are strictly blocked without hardware sensor
        vm.selectMethod(QiblaMode.HONEST_COMPASS)
        assertEquals(QiblaMode.SHADOW_MATCH, vm.uiState.value.mode)
        vm.selectMethod(QiblaMode.AUTO_ROTATE_MAP)
        assertEquals(QiblaMode.SHADOW_MATCH, vm.uiState.value.mode)
    }

    @Test
    fun `mid-session offline suggests SHADOW_MATCH or HONEST_COMPASS without hijacking`() {
        val daytimeMillis = utc("2026-06-21T05:00:00Z")
        val nightMillis = utc("2026-06-21T22:00:00Z")

        // Online daytime session going offline suggests SHADOW_MATCH without hijacking
        val vmDay = createVm(nowMillis = daytimeMillis)
        vmDay.setLocation(cairo, "Cairo")
        vmDay.setHasMapTilesOrInternet(true)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vmDay.uiState.value.mode)

        vmDay.setHasMapTilesOrInternet(false)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vmDay.uiState.value.mode)
        assertEquals(QiblaSuggestion.OFFLINE_USE_SHADOW, vmDay.uiState.value.suggestion)

        // User taps the suggestion CTA to switch voluntarily
        vmDay.selectMethod(QiblaMode.SHADOW_MATCH)
        assertEquals(QiblaMode.SHADOW_MATCH, vmDay.uiState.value.mode)
        assertNull(vmDay.uiState.value.suggestion)

        // Coming back online does NOT hijack the user out of SHADOW_MATCH
        vmDay.setHasMapTilesOrInternet(true)
        assertEquals(QiblaMode.SHADOW_MATCH, vmDay.uiState.value.mode)

        // Online night session going offline suggests HONEST_COMPASS without hijacking
        val vmNight = createVm(nowMillis = nightMillis)
        vmNight.setLocation(cairo, "Cairo")
        vmNight.setHasMapTilesOrInternet(true)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vmNight.uiState.value.mode)

        vmNight.setHasMapTilesOrInternet(false)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vmNight.uiState.value.mode)
        assertEquals(QiblaSuggestion.OFFLINE_USE_COMPASS, vmNight.uiState.value.suggestion)

        // Coming back online clears the offline suggestion quietly
        vmNight.setHasMapTilesOrInternet(true)
        assertEquals(QiblaMode.AUTO_ROTATE_MAP, vmNight.uiState.value.mode)
        assertNull(vmNight.uiState.value.suggestion)
    }

    @Test
    fun `confidence cone scales honestly with health and FOP error and caps at 90 degrees`() {
        assertEquals(12f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.CLEAN, null), 1e-4f)
        assertEquals(12f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.CLEAN, 5.0), 1e-4f)
        assertEquals(22f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.CLEAN, 22.0), 1e-4f)
        assertEquals(32f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.CAUTION, null), 1e-4f)
        assertEquals(40f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.CAUTION, 40.0), 1e-4f)
        assertEquals(55f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.JAMMED, null), 1e-4f)
        assertEquals(90f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.JAMMED, 120.0), 1e-4f)
        assertEquals(0f, QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(MagneticHealth.UNAVAILABLE, 15.0), 1e-4f)
    }
}
