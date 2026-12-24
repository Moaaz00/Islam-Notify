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
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exhaustive transition matrix and anti-stuck invariants for the directional
 * `CLEAN` ↔ `CAUTION` ↔ `JAMMED` magnetic-health state machine in [QiblaViewModel].
 */
class QiblaHealthStateMachineTest {

    private class FakeSensorSource(
        private val hasMagnetometer: Boolean = true,
    ) : QiblaSensorSource {
        override fun capabilities(): DeviceSensorCapabilities = DeviceSensorCapabilities(
            hasMagnetometer = hasMagnetometer,
            hasUncalibratedMagnetometer = hasMagnetometer,
            hasRealGyroscope = true,
            hasRotationVector = hasMagnetometer,
            hasGeomagneticRotationVector = hasMagnetometer,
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

    private class TestHarness(hasMagnetometer: Boolean = true) {
        var nowMillis: Long = 10_000L
        val vm: QiblaViewModel = QiblaViewModel(
            sensorSource = FakeSensorSource(hasMagnetometer),
            locationRepository = FakeLocationRepository(),
            searchRepository = FakeSearchRepository(),
            overrideScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            clockMillis = { nowMillis },
        )

        init {
            vm.setLocation(CAIRO, "Cairo")
        }

        fun emit(health: MagneticHealth, stepMs: Long = 0L, checkSuggestionSync: Boolean = true) {
            nowMillis += stepMs
            vm.onHeadingReading(
                com.islamnotify.qibla.domain.sensor.HeadingReading(
                    trueNorthHeadingDeg = vm.uiState.value.qiblaBearingDeg ?: 136.0,
                    conservativeErrorDeg = null,
                    provider = com.islamnotify.qibla.domain.sensor.HeadingProviderType.ROTATION_VECTOR,
                    isTrueNorthCorrected = true,
                    pitchDeg = 0.0,
                    rollDeg = 0.0,
                    isTooTilted = false,
                    timestampNanos = nowMillis * 1_000_000L,
                ),
            )
            vm.onMagneticHealthReport(
                MagneticHealthReport(
                    health = health,
                    measuredMicroTesla = when (health) {
                        MagneticHealth.CLEAN -> 43.0
                        MagneticHealth.CAUTION -> 50.0
                        MagneticHealth.JAMMED -> 95.0
                        MagneticHealth.UNAVAILABLE -> null
                    },
                    expectedMicroTesla = 43.0,
                    inclinationErrorDeg = if (health == MagneticHealth.JAMMED) 25.0 else 0.0,
                    fieldVarianceMicroTesla = if (health == MagneticHealth.JAMMED) 12.0 else 0.5,
                    gyroMagMismatchDeg = null,
                    reasons = if (health == MagneticHealth.UNAVAILABLE) listOf("NaN frame") else emptyList(),
                ),
            )
            if (checkSuggestionSync) {
                assertConeSuggestionInSync()
            }
        }

        fun emitSteady(
            health: MagneticHealth,
            durationMs: Long,
            stepMs: Long = 50L,
            checkSuggestionSync: Boolean = true,
        ) {
            var elapsed = 0L
            emit(health, stepMs = 0L, checkSuggestionSync = checkSuggestionSync)
            while (elapsed < durationMs) {
                val delta = minOf(stepMs, durationMs - elapsed)
                elapsed += delta
                emit(health, stepMs = delta, checkSuggestionSync = checkSuggestionSync)
            }
        }

        fun seedCleanBaseline() {
            emit(MagneticHealth.CLEAN)
            assertEquals(MagneticHealth.CLEAN, vm.uiState.value.magneticHealth)
        }

        fun seedHealth(health: MagneticHealth) {
            repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
                emit(health, stepMs = 40L)
            }
            assertEquals(health, vm.uiState.value.magneticHealth)
        }

        fun assertConeSuggestionInSync() {
            val state = vm.uiState.value
            if (state.mode == QiblaMode.HONEST_COMPASS) {
                val showSuggestion = state.hasMapTilesOrInternet &&
                    (state.basicCompassHealth == MagneticHealth.CAUTION ||
                        state.basicCompassHealth == MagneticHealth.JAMMED)
                if (showSuggestion) {
                    assertTrue(
                        "Confidence cone must widen when ${state.basicCompassHealth}",
                        state.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG,
                    )
                    assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, state.suggestion)
                } else {
                    assertNull("Suggestion must clear when ${state.basicCompassHealth}", state.suggestion)
                }
            }
        }
    }

    @Test
    fun `1 CLEAN to CAUTION after 1_5s steady CAUTION`() {
        val h = TestHarness()
        h.seedCleanBaseline()

        h.emit(MagneticHealth.CAUTION)
        h.emit(MagneticHealth.CAUTION, stepMs = QiblaViewModel.HEALTH_ESCALATION_HOLD_MS - 1L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)

        h.emit(MagneticHealth.CAUTION, stepMs = 1L)
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `2 CLEAN to JAMMED direct jump after 1_5s steady JAMMED`() {
        val h = TestHarness()
        h.seedCleanBaseline()

        h.emit(MagneticHealth.JAMMED)
        h.emit(MagneticHealth.JAMMED, stepMs = QiblaViewModel.HEALTH_ESCALATION_HOLD_MS - 1L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)

        h.emit(MagneticHealth.JAMMED, stepMs = 1L)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `3 CLEAN to CAUTION under noisy CAUTION and JAMMED alternation never gets stuck on CLEAN`() {
        val h = TestHarness()
        h.seedCleanBaseline()

        val alternating = listOf(MagneticHealth.CAUTION, MagneticHealth.JAMMED)
        repeat(40) { idx ->
            h.emit(alternating[idx % alternating.size], stepMs = 40L)
        }
        // 40 * 40ms = 1600ms >= 1500ms -> conservatively escalates to CAUTION, never stuck on CLEAN!
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `4 CAUTION to JAMMED after dwell and 1_5s steady JAMMED`() {
        val h = TestHarness()
        h.seedHealth(MagneticHealth.CAUTION)

        h.emitSteady(MagneticHealth.JAMMED, durationMs = QiblaViewModel.HEALTH_MIN_DWELL_COOLDOWN_MS - 100L)
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)

        // Dwell finishes at +100ms; pending start was NOT reset, so it transitions promptly!
        h.emit(MagneticHealth.JAMMED, stepMs = 100L)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `5 JAMMED to CAUTION after dwell and 2_5s steady CAUTION`() {
        val h = TestHarness()
        h.seedHealth(MagneticHealth.JAMMED)

        h.emitSteady(MagneticHealth.CAUTION, durationMs = QiblaViewModel.HEALTH_RECOVERY_HOLD_MS - 1L)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)

        h.emit(MagneticHealth.CAUTION, stepMs = 1L)
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `6 JAMMED to CAUTION under noisy CLEAN and CAUTION alternation never gets stuck on JAMMED`() {
        val h = TestHarness()
        h.seedHealth(MagneticHealth.JAMMED)

        val alternating = listOf(MagneticHealth.CLEAN, MagneticHealth.CAUTION)
        repeat(65) { idx ->
            h.emit(alternating[idx % alternating.size], stepMs = 40L)
        }
        // 65 * 40ms = 2600ms >= 2500ms -> conservatively recovers to CAUTION, never stuck on JAMMED!
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `7 JAMMED to CLEAN direct recovery after dwell and 2_5s steady CLEAN`() {
        val h = TestHarness()
        h.seedHealth(MagneticHealth.JAMMED)

        h.emitSteady(MagneticHealth.CLEAN, durationMs = QiblaViewModel.HEALTH_RECOVERY_HOLD_MS - 1L)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)

        h.emit(MagneticHealth.CLEAN, stepMs = 1L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `8 CAUTION to CLEAN after dwell and 2_5s steady CLEAN`() {
        val h = TestHarness()
        h.seedHealth(MagneticHealth.CAUTION)

        h.emitSteady(MagneticHealth.CLEAN, durationMs = QiblaViewModel.HEALTH_RECOVERY_HOLD_MS - 1L)
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)

        h.emit(MagneticHealth.CLEAN, stepMs = 1L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `9 one-second periodic CLEAN and JAMMED oscillation produces zero transitions`() {
        val h = TestHarness()
        h.seedCleanBaseline()
        var transitions = 0
        var last = h.vm.uiState.value.magneticHealth

        repeat(5) {
            repeat(5) {
                h.emit(MagneticHealth.JAMMED, stepMs = 200L)
                if (h.vm.uiState.value.magneticHealth != last) {
                    transitions++
                    last = h.vm.uiState.value.magneticHealth
                }
            }
            repeat(5) {
                h.emit(MagneticHealth.CLEAN, stepMs = 200L)
                if (h.vm.uiState.value.magneticHealth != last) {
                    transitions++
                    last = h.vm.uiState.value.magneticHealth
                }
            }
        }
        assertEquals(0, transitions)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `10 rapid 25Hz CLEAN CAUTION JAMMED flicker produces zero transitions`() {
        val h = TestHarness()
        h.seedCleanBaseline()
        val cycle = listOf(MagneticHealth.CLEAN, MagneticHealth.CAUTION, MagneticHealth.JAMMED)
        var transitions = 0
        var last = h.vm.uiState.value.magneticHealth

        repeat(100) { idx ->
            h.emit(cycle[idx % cycle.size], stepMs = 40L)
            if (h.vm.uiState.value.magneticHealth != last) {
                transitions++
                last = h.vm.uiState.value.magneticHealth
            }
        }
        assertEquals(0, transitions)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `11 transient UNAVAILABLE while hasMagnetometer is true does not flash or reset dwell`() {
        val h = TestHarness(hasMagnetometer = true)
        h.seedCleanBaseline()

        h.emit(MagneticHealth.JAMMED, stepMs = 0L)
        h.emit(MagneticHealth.JAMMED, stepMs = 700L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)

        // Single NaN frame in the middle of an escalation must NOT flash UNAVAILABLE or wipe hold timer!
        h.emit(MagneticHealth.UNAVAILABLE, stepMs = 50L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
        assertFalse(h.vm.uiState.value.showLiveConfidenceCone)

        // Remaining 750ms completes the original 1500ms escalation!
        h.emit(MagneticHealth.JAMMED, stepMs = 750L)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)
    }

    @Test
    fun `12 cold open indoors adopts JAMMED after 3 samples (~120ms) without 1_5s green flash`() {
        val h = TestHarness()

        h.emit(MagneticHealth.JAMMED, stepMs = 0L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
        h.emit(MagneticHealth.JAMMED, stepMs = 40L)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
        h.emit(MagneticHealth.JAMMED, stepMs = 40L)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.basicCompassHealth)
        assertTrue(h.vm.uiState.value.confidenceConeHalfAngleDeg > QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, h.vm.uiState.value.suggestion)
    }

    @Test
    fun `13 confidence cone and SWITCH_TO_MANUAL_MAP suggestion stay 100 percent synchronized`() {
        val h = TestHarness()
        h.seedCleanBaseline()
        // HONEST_COMPASS requires a current heading sample alongside clean magnetic field samples
        h.vm.onHeadingReading(
            com.islamnotify.qibla.domain.sensor.HeadingReading(
                trueNorthHeadingDeg = h.vm.uiState.value.qiblaBearingDeg!!,
                conservativeErrorDeg = null,
                provider = com.islamnotify.qibla.domain.sensor.HeadingProviderType.ROTATION_VECTOR,
                isTrueNorthCorrected = true,
                pitchDeg = 0.0,
                rollDeg = 0.0,
                isTooTilted = false,
                timestampNanos = 1L,
            ),
        )
        repeat(QiblaViewModel.INITIAL_HEALTH_CONFIRM_SAMPLES) {
            h.emit(MagneticHealth.CLEAN, stepMs = 40L, checkSuggestionSync = false)
        }
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.basicCompassHealth)
        assertNull(h.vm.uiState.value.suggestion)

        // Escalate directly to JAMMED -> cone widens + suggestion appears together
        h.emitSteady(MagneticHealth.JAMMED, durationMs = QiblaViewModel.HEALTH_ESCALATION_HOLD_MS)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.basicCompassHealth)
        assertTrue(h.vm.uiState.value.confidenceConeHalfAngleDeg >= QiblaFallbackMath.JAMMED_CONE_HALF_ANGLE_DEG)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, h.vm.uiState.value.suggestion)

        // Step down to CAUTION -> amber cone and SWITCH_TO_MANUAL_MAP suggestion both remain
        h.emitSteady(MagneticHealth.CAUTION, durationMs = QiblaViewModel.HEALTH_RECOVERY_HOLD_MS)
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.basicCompassHealth)
        assertEquals(QiblaFallbackMath.CAUTION_CONE_HALF_ANGLE_DEG, h.vm.uiState.value.confidenceConeHalfAngleDeg, 0.1f)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, h.vm.uiState.value.suggestion)

        // Recover to CLEAN -> cone narrows and suggestion clears
        h.emitSteady(MagneticHealth.CLEAN, durationMs = QiblaViewModel.HEALTH_RECOVERY_HOLD_MS)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.basicCompassHealth)
        assertEquals(QiblaFallbackMath.CLEAN_CONE_HALF_ANGLE_DEG, h.vm.uiState.value.confidenceConeHalfAngleDeg, 0.1f)
        assertNull(h.vm.uiState.value.suggestion)
    }

    @Test
    fun `14 dismissed suggestion in CAUTION re-arms on escalation to JAMMED and on recovery to CLEAN`() {
        val h = TestHarness()
        h.seedHealth(MagneticHealth.CAUTION)
        h.vm.onHeadingReading(
            com.islamnotify.qibla.domain.sensor.HeadingReading(
                trueNorthHeadingDeg = h.vm.uiState.value.qiblaBearingDeg!!,
                conservativeErrorDeg = null,
                provider = com.islamnotify.qibla.domain.sensor.HeadingProviderType.ROTATION_VECTOR,
                isTrueNorthCorrected = true,
                pitchDeg = 0.0,
                rollDeg = 0.0,
                isTooTilted = false,
                timestampNanos = 1L,
            ),
        )
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, h.vm.uiState.value.suggestion)

        h.vm.dismissSuggestion()
        assertNull(h.vm.uiState.value.suggestion)
        h.emit(MagneticHealth.CAUTION, stepMs = 200L, checkSuggestionSync = false)
        assertNull(h.vm.uiState.value.suggestion)

        // Escalation CAUTION -> JAMMED re-arms the stronger red warning
        h.emitSteady(
            MagneticHealth.JAMMED,
            durationMs = QiblaViewModel.HEALTH_MIN_DWELL_COOLDOWN_MS + QiblaViewModel.HEALTH_ESCALATION_HOLD_MS,
            checkSuggestionSync = false,
        )
        assertEquals(MagneticHealth.JAMMED, h.vm.uiState.value.magneticHealth)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, h.vm.uiState.value.suggestion)

        // Dismiss in JAMMED, step down to CAUTION -> stays dismissed
        h.vm.dismissSuggestion()
        assertNull(h.vm.uiState.value.suggestion)
        h.emitSteady(
            MagneticHealth.CAUTION,
            durationMs = QiblaViewModel.HEALTH_MIN_DWELL_COOLDOWN_MS + QiblaViewModel.HEALTH_RECOVERY_HOLD_MS,
            checkSuggestionSync = false,
        )
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)
        assertNull(h.vm.uiState.value.suggestion)

        // Recover to CLEAN -> re-arms for a future CAUTION
        h.emitSteady(
            MagneticHealth.CLEAN,
            durationMs = QiblaViewModel.HEALTH_MIN_DWELL_COOLDOWN_MS + QiblaViewModel.HEALTH_RECOVERY_HOLD_MS,
            checkSuggestionSync = false,
        )
        assertEquals(MagneticHealth.CLEAN, h.vm.uiState.value.magneticHealth)
        assertNull(h.vm.uiState.value.suggestion)

        h.emitSteady(MagneticHealth.CAUTION, durationMs = QiblaViewModel.HEALTH_MIN_DWELL_COOLDOWN_MS + QiblaViewModel.HEALTH_ESCALATION_HOLD_MS)
        assertEquals(MagneticHealth.CAUTION, h.vm.uiState.value.magneticHealth)
        assertEquals(QiblaSuggestion.SWITCH_TO_MANUAL_MAP, h.vm.uiState.value.suggestion)
    }

    private companion object {
        val CAIRO = GeoPoint(latitude = 30.0444, longitude = 31.2357)
    }
}
