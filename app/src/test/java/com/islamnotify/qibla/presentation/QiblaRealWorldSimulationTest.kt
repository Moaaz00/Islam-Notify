package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.PersistedQiblaLocation
import com.islamnotify.qibla.data.location.QiblaLocationRepository
import com.islamnotify.qibla.data.location.QiblaLocationSearchRepository
import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingProviderType
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticExpectation
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import com.islamnotify.qibla.domain.sensor.MagneticInterferenceEvaluator
import com.islamnotify.qibla.domain.sensor.MagneticSample
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end 25 Hz (40 ms/sample) real-world physics simulation driving raw uncalibrated
 * magnetometer vectors `(rawX, rawY, rawZ, biasX, biasY, biasZ)` + gravity + timestamps through
 * the full pipeline: [MagneticInterferenceEvaluator] -> [QiblaViewModel].
 *
 * Baseline geomagnetic expectation and hard-iron bias match real telemetry captured from a
 * Samsung Galaxy A13 in Egypt (`|B| = 44.3 µT`, `dip = +45.4°`, `bias_z = -284 µT`).
 */
class QiblaRealWorldSimulationTest {

    private class FakeSensorSource : QiblaSensorSource {
        override fun capabilities(): DeviceSensorCapabilities = DeviceSensorCapabilities(
            hasMagnetometer = true,
            hasUncalibratedMagnetometer = true,
            hasRealGyroscope = true,
            hasRotationVector = true,
            hasGeomagneticRotationVector = true,
            hasAccelerometer = true,
        )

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

    private class SimHarness {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val evaluator = MagneticInterferenceEvaluator()
        var nowMillis: Long = 1_000_000L
        var nowNanos: Long = 1_000_000_000L
        val vm = QiblaViewModel(
            sensorSource = FakeSensorSource(),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = scope,
            clockMillis = { nowMillis },
        )
        val healthTransitions = mutableListOf<Pair<Long, MagneticHealth>>()
        val rawEvaluatorTransitions = mutableListOf<MagneticHealth>()
        val haptics = mutableListOf<Unit>()
        private var lastDisplayedHealth: MagneticHealth
        private var lastRawHealth: MagneticHealth? = null
        private val hapticJob = scope.launch {
            vm.hapticEvents.collect { haptics.add(it) }
        }

        init {
            vm.setLocation(CAIRO, "Cairo")
            lastDisplayedHealth = vm.uiState.value.magneticHealth
        }

        val qiblaBearingDeg: Double
            get() = requireNotNull(vm.uiState.value.qiblaBearingDeg)

        fun step(
            magnitudeUt: Double,
            inclinationDeg: Double,
            headingDeg: Double = qiblaBearingDeg,
            biasX: Float = A13_BIAS_X,
            biasY: Float = A13_BIAS_Y,
            biasZ: Float = A13_BIAS_Z,
            gravity: FloatArray = FLAT_GRAVITY,
            stepMs: Long = SAMPLE_PERIOD_MS,
        ): MagneticHealthReport {
            nowMillis += stepMs
            nowNanos += stepMs * 1_000_000L

            val sample = buildUncalibratedSample(
                magnitudeUt = magnitudeUt,
                inclinationDeg = inclinationDeg,
                headingDeg = headingDeg,
                biasX = biasX,
                biasY = biasY,
                biasZ = biasZ,
                timestampNanos = nowNanos,
            )
            val report = evaluator.evaluate(
                sample = sample,
                expectation = A13_EXPECTATION,
                gravityVector = gravity,
            )
            if (lastRawHealth != null && report.health != lastRawHealth) {
                rawEvaluatorTransitions.add(report.health)
            }
            lastRawHealth = report.health

            vm.onMagneticHealthReport(report)
            vm.onHeadingReading(
                HeadingReading(
                    trueNorthHeadingDeg = headingDeg,
                    conservativeErrorDeg = if (report.health == MagneticHealth.CLEAN) 5.0 else 25.0,
                    provider = HeadingProviderType.ROTATION_VECTOR,
                    isTrueNorthCorrected = true,
                    pitchDeg = 0.0,
                    rollDeg = 0.0,
                    isTooTilted = false,
                    timestampNanos = nowNanos,
                ),
            )

            val displayed = vm.uiState.value.magneticHealth
            if (displayed != lastDisplayedHealth) {
                healthTransitions.add(nowMillis to displayed)
                lastDisplayedHealth = displayed
            }
            return report
        }

        fun stepRaw(
            sample: MagneticSample,
            gravity: FloatArray = FLAT_GRAVITY,
            headingDeg: Double = qiblaBearingDeg,
            stepMs: Long = SAMPLE_PERIOD_MS,
        ): MagneticHealthReport {
            nowMillis += stepMs
            nowNanos += stepMs * 1_000_000L
            val report = evaluator.evaluate(
                sample = sample,
                expectation = A13_EXPECTATION,
                gravityVector = gravity,
            )
            if (lastRawHealth != null && report.health != lastRawHealth) {
                rawEvaluatorTransitions.add(report.health)
            }
            lastRawHealth = report.health

            vm.onMagneticHealthReport(report)
            if (headingDeg.isFinite()) {
                vm.onHeadingReading(
                    HeadingReading(
                        trueNorthHeadingDeg = headingDeg,
                        conservativeErrorDeg = if (report.health == MagneticHealth.CLEAN) 5.0 else 25.0,
                        provider = HeadingProviderType.ROTATION_VECTOR,
                        isTrueNorthCorrected = true,
                        pitchDeg = 0.0,
                        rollDeg = 0.0,
                        isTooTilted = false,
                        timestampNanos = nowNanos,
                    ),
                )
            }

            val displayed = vm.uiState.value.magneticHealth
            if (displayed != lastDisplayedHealth) {
                healthTransitions.add(nowMillis to displayed)
                lastDisplayedHealth = displayed
            }
            assertUiStateFinite()
            return report
        }

        fun assertUiStateFinite() {
            val s = vm.uiState.value
            assertTrue("headingDeg must be finite: ${s.headingDeg}", s.headingDeg.isFinite())
            assertTrue("activeHeadingDeg must be finite: ${s.activeHeadingDeg}", s.activeHeadingDeg.isFinite())
            s.relativeArrowDeg?.let { assertTrue("relativeArrowDeg must be finite: $it", it.isFinite()) }
            assertTrue("coneHalfAngleDeg must be finite: ${s.confidenceConeHalfAngleDeg}", s.confidenceConeHalfAngleDeg.isFinite())
        }

        fun clearTransitionHistory() {
            healthTransitions.clear()
            rawEvaluatorTransitions.clear()
            haptics.clear()
        }

        fun cleanup() {
            hapticJob.cancel()
        }
    }

    @Test
    fun `scenario 1 closed bedroom with Galaxy A13 telemetry opens in CAUTION amber with no red panic`() {
        val sim = SimHarness()
        try {
            // 5 seconds at 25 Hz (125 samples) with real Galaxy A13 numbers:
            // |B| ≈ 39.1 µT (11.7% off 44.3 µT), dip ≈ -1.2° (Δ = 46.6°), bias_z = -284 µT.
            repeat(125) { i ->
                val jitterMag = 0.35 * sin(i * 0.4)
                val jitterDip = 0.8 * cos(i * 0.3)
                sim.step(
                    magnitudeUt = 39.1 + jitterMag,
                    inclinationDeg = -1.2 + jitterDip,
                )
                assertEquals(QiblaMode.HONEST_COMPASS, sim.vm.uiState.value.mode)
                assertTrue(
                    "Bedroom must never panic to JAMMED (sample $i)",
                    sim.vm.uiState.value.magneticHealth != MagneticHealth.JAMMED,
                )
                val expectedSuggestion = if (sim.vm.uiState.value.basicCompassHealth == MagneticHealth.CAUTION ||
                    sim.vm.uiState.value.basicCompassHealth == MagneticHealth.JAMMED
                ) {
                    QiblaSuggestion.SWITCH_TO_MANUAL_MAP
                } else {
                    null
                }
                assertEquals(expectedSuggestion, sim.vm.uiState.value.suggestion)
            }

            val state = sim.vm.uiState.value
            assertEquals(MagneticHealth.CAUTION, state.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, state.suggestion)
            assertTrue(state.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG)
            assertFalse(state.isAligned)
            // Only the cold-start adoption CLEAN -> CAUTION occurred; zero flicker afterwards.
            assertEquals(1, sim.healthTransitions.size)
            assertEquals(0, sim.haptics.size)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 2 bedroom to balcony walk smoothly recovers to CLEAN with alignment glow and single haptic`() {
        val sim = SimHarness()
        try {
            // Start in closed bedroom for 2s (50 samples).
            repeat(50) {
                sim.step(magnitudeUt = 39.1, inclinationDeg = -1.2)
            }
            assertEquals(MagneticHealth.CAUTION, sim.vm.uiState.value.magneticHealth)
            assertTrue(sim.vm.uiState.value.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG)
            assertFalse(sim.vm.uiState.value.isAligned)
            sim.clearTransitionHistory()

            // Continuous 8s walk (200 samples) from bedroom (39.1 µT, -1.2°) -> balcony (44.1 µT, +41.4°).
            val rampSteps = 200
            for (i in 1..rampSteps) {
                val t = i.toDouble() / rampSteps
                val mag = lerp(39.1, 44.1, t)
                val dip = lerp(-1.2, 41.4, t)
                sim.step(magnitudeUt = mag, inclinationDeg = dip)
            }

            // Stand steady on the balcony for 4s (100 samples) pointing toward Qibla.
            var recoveredAtMs: Long? = null
            val balconyStartMs = sim.nowMillis
            repeat(100) {
                sim.step(magnitudeUt = 44.1, inclinationDeg = 41.4)
                if (recoveredAtMs == null && sim.vm.uiState.value.magneticHealth == MagneticHealth.CLEAN) {
                    recoveredAtMs = sim.nowMillis
                }
            }

            val state = sim.vm.uiState.value
            assertEquals(MagneticHealth.CLEAN, state.magneticHealth)
            assertEquals(QiblaMode.HONEST_COMPASS, state.mode)
            assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, state.confidenceConeHalfAngleDeg, 0.1f)
            assertNull(state.suggestion)
            assertTrue("Green alignment glow should activate on balcony", state.isAligned)
            assertEquals("Single haptic tick on recovery", 1, sim.haptics.size)
            assertEquals(
                "Single smooth CAUTION -> CLEAN transition",
                listOf(MagneticHealth.CLEAN),
                sim.healthTransitions.map { it.second },
            )
            // Recovery should complete no later than ~3s onto the balcony.
            val recoveryElapsed = (recoveredAtMs ?: Long.MAX_VALUE) - balconyStartMs
            assertTrue("Expected smooth recovery within 3s on balcony, was ${recoveryElapsed}ms", recoveryElapsed <= 3_000L)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 3 balcony to laptop steel desk escalates cleanly to JAMMED with manual map suggestion`() {
        val sim = SimHarness()
        try {
            // Start cleanly on the balcony for 2s (50 samples).
            repeat(50) {
                sim.step(magnitudeUt = 44.0, inclinationDeg = 45.4)
            }
            assertEquals(MagneticHealth.CLEAN, sim.vm.uiState.value.magneticHealth)
            assertTrue(sim.vm.uiState.value.isAligned)
            sim.clearTransitionHistory()

            // Walk over 1.5s (38 samples) to laptop/steel desk: |B| = 30.2 µT, dip Δ = 34° (dip = 11.4°).
            val walkSteps = 38
            for (i in 1..walkSteps) {
                val t = i.toDouble() / walkSteps
                sim.step(
                    magnitudeUt = lerp(44.0, 30.2, t),
                    inclinationDeg = lerp(45.4, 11.4, t),
                )
            }

            // Sit at the desk for 4s (100 samples).
            repeat(100) {
                sim.step(magnitudeUt = 30.2, inclinationDeg = 11.4)
            }

            val state = sim.vm.uiState.value
            assertEquals(MagneticHealth.JAMMED, state.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, state.suggestion)
            assertTrue(state.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG)
            assertFalse(state.isAligned)
            assertEquals(QiblaMode.HONEST_COMPASS, state.mode)
            assertEquals(
                "No flickering: transitions must be monotonic toward JAMMED",
                sim.healthTransitions.map { severity(it.second) }.sorted(),
                sim.healthTransitions.map { severity(it.second) },
            )
            assertTrue(sim.healthTransitions.size <= 2)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 4 magnetic phone case jams then removing case recovers cleanly to CLEAN`() {
        val sim = SimHarness()
        try {
            // Baseline clean 2s (50 samples).
            repeat(50) {
                sim.step(magnitudeUt = 44.0, inclinationDeg = 45.4)
            }
            assertEquals(MagneticHealth.CLEAN, sim.vm.uiState.value.magneticHealth)

            // Attach magnetic case / earbuds: |B| jumps 44 -> 92 µT with strong bias shift.
            repeat(75) { // 3s
                sim.step(
                    magnitudeUt = 92.0,
                    inclinationDeg = 15.0,
                    biasX = A13_BIAS_X + 40f,
                    biasY = A13_BIAS_Y + 30f,
                )
            }
            assertEquals(MagneticHealth.JAMMED, sim.vm.uiState.value.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, sim.vm.uiState.value.suggestion)
            assertFalse(sim.vm.uiState.value.isAligned)

            // Remove case: back to 44 µT / +45.4° / original bias for 6s (150 samples).
            repeat(150) {
                sim.step(magnitudeUt = 44.0, inclinationDeg = 45.4)
            }
            val recovered = sim.vm.uiState.value
            assertEquals(MagneticHealth.CLEAN, recovered.magneticHealth)
            assertNull(recovered.suggestion)
            assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, recovered.confidenceConeHalfAngleDeg, 0.1f)
            assertTrue(recovered.isAligned)
            assertEquals(QiblaMode.HONEST_COMPASS, recovered.mode)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 5 concrete apartment borderline noise produces at most 1 transition over 20 seconds`() {
        val sim = SimHarness()
        try {
            // 500 samples at 25 Hz = 20 seconds hovering around 14-16% magnitude & 19-22° dip error.
            // Starts at 14% / 19° (CLEAN), oscillates across the 15% / 20° enter boundaries at ~1 Hz.
            repeat(500) { i ->
                val phase = sin(2.0 * PI * i / 25.0) // 1 Hz oscillation
                val relErr = 0.15 + 0.01 * phase // 14.0% .. 16.0%
                val dipErr = 20.5 + 1.5 * phase // 19.0° .. 22.0°
                val mag = A13_EXPECTATION.expectedMicroTesla * (1.0 - relErr)
                val dip = A13_EXPECTATION.expectedInclinationDeg - dipErr
                sim.step(magnitudeUt = mag, inclinationDeg = dip)
            }

            assertTrue(
                "Expected <= 1 displayed transition over 20s borderline noise, got ${sim.healthTransitions}",
                sim.healthTransitions.size <= 1,
            )
            assertTrue(
                "Expected <= 1 raw evaluator transition (Schmitt deadband), got ${sim.rawEvaluatorTransitions}",
                sim.rawEvaluatorTransitions.size <= 1,
            )
            assertEquals(MagneticHealth.CAUTION, sim.vm.uiState.value.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, sim.vm.uiState.value.suggestion)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 6 elevator steel lobby jams with high swing then street recovers cleanly to CLEAN`() {
        val sim = SimHarness()
        try {
            // 4s (100 samples) inside elevator: |B| drops around 16 µT with 18 µT soft-iron swing while turning.
            repeat(100) { i ->
                val mag = 16.0 + 9.0 * sin(i * 0.6) // 7..25 µT -> 18 µT swing
                val dip = 10.0 + 12.0 * cos(i * 0.5)
                val heading = (i * 5.0) % 360.0
                sim.step(magnitudeUt = mag, inclinationDeg = dip, headingDeg = heading)
            }
            assertEquals(MagneticHealth.JAMMED, sim.vm.uiState.value.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, sim.vm.uiState.value.suggestion)
            assertTrue(sim.vm.uiState.value.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG)
            assertFalse(sim.vm.uiState.value.isAligned)
            sim.clearTransitionHistory()

            // Step out into the street: steady 44.3 µT, +45.4° dip for 6s (150 samples).
            repeat(150) {
                sim.step(magnitudeUt = 44.3, inclinationDeg = 45.4)
            }
            val streetState = sim.vm.uiState.value
            assertEquals(MagneticHealth.CLEAN, streetState.magneticHealth)
            assertNull(streetState.suggestion)
            assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, streetState.confidenceConeHalfAngleDeg, 0.1f)
            assertTrue(streetState.isAligned)
            assertEquals(QiblaMode.HONEST_COMPASS, streetState.mode)
            assertEquals(
                "Street recovery must be monotonic toward CLEAN without ping-pong",
                sim.healthTransitions.map { severity(it.second) }.sortedDescending(),
                sim.healthTransitions.map { severity(it.second) },
            )
            assertTrue(sim.healthTransitions.size <= 2)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 7 chaotic apartment walk with per-axis noise doorframe spike fridge living room and balcony`() {
        val sim = SimHarness()
        val rng = Random(7)
        try {
            fun noisySample(
                magUt: Double,
                dipDeg: Double,
                axisNoiseUt: Double,
                headingDeg: Double = sim.qiblaBearingDeg,
            ): MagneticSample {
                val base = buildUncalibratedSample(
                    magnitudeUt = magUt,
                    inclinationDeg = dipDeg,
                    headingDeg = headingDeg,
                    biasX = A13_BIAS_X,
                    biasY = A13_BIAS_Y,
                    biasZ = A13_BIAS_Z,
                    timestampNanos = sim.nowNanos + SAMPLE_PERIOD_MS * 1_000_000L,
                )
                return base.copy(
                    rawX = base.rawX + ((rng.nextDouble() * 2.0 - 1.0) * axisNoiseUt).toFloat(),
                    rawY = base.rawY + ((rng.nextDouble() * 2.0 - 1.0) * axisNoiseUt).toFloat(),
                    rawZ = base.rawZ + ((rng.nextDouble() * 2.0 - 1.0) * axisNoiseUt).toFloat(),
                )
            }

            // 1. Bedroom: ~39 µT, dip off (-1.2°), ±1.6 µT/axis noise for 3s (75 samples).
            repeat(75) {
                sim.stepRaw(noisySample(39.0, -1.2, axisNoiseUt = 1.6))
            }
            assertEquals(MagneticHealth.CAUTION, sim.vm.uiState.value.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, sim.vm.uiState.value.suggestion)
            sim.clearTransitionHistory()

            // 2. Sudden metal doorframe spike: 78 µT for 0.4s (10 samples) + return to bedroom for 2s (50 samples).
            repeat(10) {
                sim.stepRaw(noisySample(78.0, 20.0, axisNoiseUt = 2.0))
                assertTrue(
                    "Brief 0.4s doorframe spike must not strobe to JAMMED",
                    sim.vm.uiState.value.magneticHealth != MagneticHealth.JAMMED,
                )
            }
            repeat(50) {
                sim.stepRaw(noisySample(39.0, -1.2, axisNoiseUt = 1.6))
                assertTrue(
                    "Post-doorframe window decay must not strobe to JAMMED",
                    sim.vm.uiState.value.magneticHealth != MagneticHealth.JAMMED,
                )
            }
            assertEquals(0, sim.healthTransitions.size)

            // 3. Walk past fridge: 22 µT, dip 5°, ±2.2 µT/axis noise for 4s (100 samples) -> JAMMED RED.
            repeat(100) {
                sim.stepRaw(noisySample(22.0, 5.0, axisNoiseUt = 2.2))
            }
            assertEquals(MagneticHealth.JAMMED, sim.vm.uiState.value.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, sim.vm.uiState.value.suggestion)
            assertFalse(sim.vm.uiState.value.isAligned)

            // 4. Living room: ~38 µT, dip 5°, ±1.5 µT/axis noise for 4s (100 samples) -> steps down to CAUTION, not stuck on RED!
            repeat(100) {
                sim.stepRaw(noisySample(38.0, 5.0, axisNoiseUt = 1.5))
            }
            assertEquals(MagneticHealth.CAUTION, sim.vm.uiState.value.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, sim.vm.uiState.value.suggestion)
            assertTrue(sim.vm.uiState.value.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG)

            // 5. Balcony: ~44.3 µT, clean dip 45.4°, light outdoor jitter ±0.5 µT/axis for 5s (125 samples) -> CLEAN GREEN!
            repeat(125) {
                sim.stepRaw(noisySample(44.3, 45.4, axisNoiseUt = 0.5))
            }
            val finalState = sim.vm.uiState.value
            assertEquals(MagneticHealth.CLEAN, finalState.magneticHealth)
            assertNull(finalState.suggestion)
            assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, finalState.confidenceConeHalfAngleDeg, 0.1f)
            assertTrue(finalState.isAligned)
            assertEquals(QiblaMode.HONEST_COMPASS, finalState.mode)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 8 pocket pull 3D flip NaN zero vectors bad timestamps and HAL bias jump recover cleanly`() {
        val sim = SimHarness()
        try {
            // 1. Seed a gyro-vs-mag mismatch with a corrupted future timestamp to test backward-timestamp TTL expiry.
            val corruptedFutureTs = sim.nowNanos + 60_000_000_000L
            sim.evaluator.recordTurnComparison(gyroDeltaDeg = 50.0, magDeltaDeg = 0.0, timestampNanos = corruptedFutureTs)

            // 2. Pull from pocket with wild 3D gravity rotations, NaN/Inf frames, zero vectors, bad timestamps,
            //    and sudden HAL bias convergence jump (0,0,0) -> (-89.5, -52.7, -284.0).
            val wildGravities = listOf(
                floatArrayOf(0f, 9.81f, 0f),
                floatArrayOf(9.81f, 0f, 0f),
                floatArrayOf(0f, 0f, -9.81f),
                floatArrayOf(-9.81f, 0f, 0f),
                floatArrayOf(5.6f, 5.6f, 5.6f),
                floatArrayOf(0f, 0f, 0f),
                floatArrayOf(Float.NaN, 0f, 9.81f),
            )

            // Pre-convergence frames with (0, 0, 0) bias + glitches.
            repeat(15) { i ->
                val sample = when (i % 5) {
                    0 -> MagneticSample(Float.NaN, 12f, -30f, 0f, 0f, 0f, true, sim.nowNanos) // duplicate ts + NaN
                    1 -> MagneticSample(Float.POSITIVE_INFINITY, 0f, 0f, 0f, 0f, 0f, true, sim.nowNanos - 5_000_000L) // out-of-order + Inf
                    2 -> MagneticSample(0f, 0f, 0f, 0f, 0f, 0f, true, sim.nowNanos) // zero mag + duplicate ts
                    3 -> MagneticSample(10f, Float.NaN, 5f, Float.NaN, 0f, 0f, true, sim.nowNanos + 10_000_000L) // NaN bias
                    else -> buildUncalibratedSample(44.3, 45.4, 90.0, 0f, 0f, 0f, sim.nowNanos - 20_000_000L)
                }
                sim.stepRaw(sample = sample, gravity = wildGravities[i % wildGravities.size])
                assertTrue(
                    "Displayed health must never flash UNAVAILABLE while magnetometer exists",
                    sim.vm.uiState.value.magneticHealth != MagneticHealth.UNAVAILABLE,
                )
            }

            // Sudden HAL hard-iron bias convergence jump: (0, 0, 0) -> (-89.5, -52.7, -284.0) while flipping phone.
            val halBiasX = -89.5f
            val halBiasY = -52.7f
            val halBiasZ = -284.0f
            repeat(30) { i ->
                val sample = if (i % 10 == 4) {
                    MagneticSample(Float.NaN, Float.NaN, Float.NaN, halBiasX, halBiasY, halBiasZ, true, sim.nowNanos)
                } else {
                    buildUncalibratedSample(44.3, 45.4, (i * 15.0) % 360.0, halBiasX, halBiasY, halBiasZ, sim.nowNanos - 1_000_000L)
                }
                sim.stepRaw(sample = sample, gravity = wildGravities[i % wildGravities.size])
                assertTrue(sim.vm.uiState.value.magneticHealth != MagneticHealth.UNAVAILABLE)
            }

            // 3. Now hold phone flat outdoors for 6s (150 samples) with settled HAL bias -> must recover cleanly to CLEAN!
            //    (Enough samples to expire the corrupted-future-timestamp gyro mismatch via GYRO_MAG_MISMATCH_TTL_SAMPLES=90.)
            repeat(150) {
                val sample = buildUncalibratedSample(
                    magnitudeUt = 44.3,
                    inclinationDeg = 45.4,
                    headingDeg = sim.qiblaBearingDeg,
                    biasX = halBiasX,
                    biasY = halBiasY,
                    biasZ = halBiasZ,
                    timestampNanos = sim.nowNanos + SAMPLE_PERIOD_MS * 1_000_000L,
                )
                sim.stepRaw(sample = sample, gravity = FLAT_GRAVITY)
            }
            val recovered = sim.vm.uiState.value
            assertEquals(MagneticHealth.CLEAN, recovered.magneticHealth)
            assertNull(recovered.suggestion)
            assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, recovered.confidenceConeHalfAngleDeg, 0.1f)
            assertTrue(recovered.isAligned)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 9 sudden magnet slam remove slam latches only on sustained hold and recovers within 4s`() {
        val sim = SimHarness()
        try {
            // 1. Outdoors clean baseline (2s = 50 samples).
            repeat(50) { sim.step(magnitudeUt = 44.3, inclinationDeg = 45.4) }
            assertEquals(MagneticHealth.CLEAN, sim.vm.uiState.value.magneticHealth)
            assertTrue(sim.vm.uiState.value.isAligned)
            sim.clearTransitionHistory()

            // 2. Sudden neodymium magnet (190 µT) held 0.6s (15 samples) then yanked away for 2.5s (63 samples).
            repeat(15) {
                sim.step(magnitudeUt = 190.0, inclinationDeg = -40.0)
            }
            repeat(63) {
                sim.step(magnitudeUt = 44.3, inclinationDeg = 45.4)
                assertTrue(
                    "Brief 0.6s magnet spike must NOT latch JAMMED",
                    sim.vm.uiState.value.magneticHealth != MagneticHealth.JAMMED,
                )
            }
            assertEquals(MagneticHealth.CLEAN, sim.vm.uiState.value.magneticHealth)

            // 3. Slam magnet (190 µT) again and hold 3s (75 samples) -> MUST turn JAMMED RED + suggestion!
            repeat(75) {
                sim.step(magnitudeUt = 190.0, inclinationDeg = -40.0)
            }
            assertEquals(MagneticHealth.JAMMED, sim.vm.uiState.value.magneticHealth)
            assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, sim.vm.uiState.value.suggestion)
            assertTrue(sim.vm.uiState.value.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG)
            assertFalse(sim.vm.uiState.value.isAligned)

            // 4. Remove permanently -> MUST recover to CLEAN GREEN within 4.0s (100 samples)!
            val removeStartMs = sim.nowMillis
            var recoveredAtMs: Long? = null
            repeat(100) {
                sim.step(magnitudeUt = 44.3, inclinationDeg = 45.4)
                if (recoveredAtMs == null && sim.vm.uiState.value.magneticHealth == MagneticHealth.CLEAN) {
                    recoveredAtMs = sim.nowMillis
                }
            }
            val elapsedMs = (recoveredAtMs ?: Long.MAX_VALUE) - removeStartMs
            assertEquals(MagneticHealth.CLEAN, sim.vm.uiState.value.magneticHealth)
            assertNull(sim.vm.uiState.value.suggestion)
            assertTrue("Expected recovery within 4.0s after removing magnet, was ${elapsedMs}ms", elapsedMs <= 4_000L)
            assertTrue(sim.vm.uiState.value.isAligned)
        } finally {
            sim.cleanup()
        }
    }

    @Test
    fun `scenario 10 borderline chaos with heavy random noise enforces dwell cooldown and never strobes`() {
        val sim = SimHarness()
        val rng = Random(42)
        try {
            // 30 seconds (750 samples at 25 Hz) of continuous pseudo-random chaos:
            // magnitude error 12..24%, dip error 14..32°.
            repeat(750) {
                val relErr = 0.12 + rng.nextDouble() * 0.12 // 12% .. 24%
                val dipErr = 14.0 + rng.nextDouble() * 18.0 // 14° .. 32°
                val mag = A13_EXPECTATION.expectedMicroTesla * (1.0 - relErr)
                val dip = A13_EXPECTATION.expectedInclinationDeg - dipErr
                sim.step(magnitudeUt = mag, inclinationDeg = dip)
            }

            val transitions = sim.healthTransitions
            // Every consecutive transition must respect HEALTH_MIN_DWELL_COOLDOWN_MS (2.5s) -> zero strobing!
            for (i in 1 until transitions.size) {
                val gapMs = transitions[i].first - transitions[i - 1].first
                assertTrue(
                    "Transition gap must be >= ${QiblaViewModel.HEALTH_MIN_DWELL_COOLDOWN_MS}ms, got ${gapMs}ms in $transitions",
                    gapMs >= QiblaViewModel.HEALTH_MIN_DWELL_COOLDOWN_MS,
                )
            }
            assertTrue(
                "30s heavy random chaos must stay calm (never strobing every 1s), got ${transitions.size}: $transitions",
                transitions.size <= 10,
            )
            // Must never mistakenly claim CLEAN during continuous 12-24% / 14-32° distortion.
            assertTrue(
                "Must remain CAUTION or JAMMED under continuous distortion, got ${sim.vm.uiState.value.magneticHealth}",
                sim.vm.uiState.value.magneticHealth != MagneticHealth.CLEAN,
            )
        } finally {
            sim.cleanup()
        }
    }

    private companion object {
        const val SAMPLE_PERIOD_MS = 40L // 25 Hz
        const val A13_BIAS_X = 12f
        const val A13_BIAS_Y = -18f
        const val A13_BIAS_Z = -284f
        val CAIRO = GeoPoint(latitude = 30.0444, longitude = 31.2357)
        val A13_EXPECTATION = MagneticExpectation(
            expectedMicroTesla = 44.3,
            expectedInclinationDeg = 45.4,
            declinationDeg = 4.5,
        )
        val FLAT_GRAVITY = floatArrayOf(0f, 0f, 9.81f)

        fun lerp(a: Double, b: Double, t: Double): Double = a + (b - a) * t.coerceIn(0.0, 1.0)

        fun severity(health: MagneticHealth): Int = when (health) {
            MagneticHealth.CLEAN -> 0
            MagneticHealth.CAUTION -> 1
            MagneticHealth.JAMMED -> 2
            MagneticHealth.UNAVAILABLE -> 3
        }

        fun buildUncalibratedSample(
            magnitudeUt: Double,
            inclinationDeg: Double,
            headingDeg: Double,
            biasX: Float,
            biasY: Float,
            biasZ: Float,
            timestampNanos: Long,
        ): MagneticSample {
            val incRad = Math.toRadians(inclinationDeg)
            val horiz = magnitudeUt * cos(incRad)
            val headingRad = Math.toRadians(headingDeg)
            val bx = -horiz * sin(headingRad)
            val by = horiz * cos(headingRad)
            val bz = -magnitudeUt * sin(incRad)
            return MagneticSample(
                rawX = (bx + biasX).toFloat(),
                rawY = (by + biasY).toFloat(),
                rawZ = (bz + biasZ).toFloat(),
                biasX = biasX,
                biasY = biasY,
                biasZ = biasZ,
                isUncalibrated = true,
                timestampNanos = timestampNanos,
            )
        }
    }
}
