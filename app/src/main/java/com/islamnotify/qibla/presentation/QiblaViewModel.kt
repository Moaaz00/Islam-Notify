package com.islamnotify.qibla.presentation

import androidx.lifecycle.ViewModel
import com.islamnotify.qibla.data.map.MapLayerStyle
import com.islamnotify.qibla.domain.QiblaModeResolver
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.QiblaModeInputs
import com.islamnotify.qibla.domain.sensor.GyroTurnTracker
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for Stage 4's unified Qibla screen shell:
 * - Lifecycle-safe sensor collection via [collectSensors] (call inside `repeatOnLifecycle(STARTED)`).
 * - Circular low-pass smoothing preventing wrap-around snaps across `0°/360°`.
 * - Alignment hysteresis (enter `<= 8°`, exit `> 12°`) with single haptic pulse on `false -> true`.
 * - Honest 2-step **Align manually** state machine with strictly opt-in pure-gyro turn guide.
 */
@HiltViewModel
class QiblaViewModel @Inject constructor(
    private val sensorSource: QiblaSensorSource,
) : ViewModel() {

    private val gyroTurnTracker = GyroTurnTracker()

    private var isUserManualOverride: Boolean = false
    private var hasReceivedAutoHeading: Boolean = false
    private var hasReceivedGyroHeading: Boolean = false
    private var lastGameRotationAzimuthDeg: Double? = null
    private var needsGyroAnchor: Boolean = false
    private var hasMapTilesOrInternet: Boolean = true
    private var isSunUsable: Boolean = false

    private val _uiState = MutableStateFlow(initialUiState())
    val uiState: StateFlow<QiblaUiState> = _uiState.asStateFlow()

    private val _hapticEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits exactly once on each `false -> true` alignment transition in live-guided modes. */
    val hapticEvents: SharedFlow<Unit> = _hapticEvents.asSharedFlow()

    private fun initialUiState(): QiblaUiState {
        val caps = sensorSource.capabilities()
        val initialMode = if (caps.hasMagnetometer) {
            QiblaMode.AUTO_ROTATE_MAP
        } else {
            QiblaMode.MANUAL_MAP
        }
        return QiblaUiState(
            mode = initialMode,
            hasRealGyroscope = caps.hasRealGyroscope,
            hasMagnetometer = caps.hasMagnetometer,
        )
    }

    /**
     * Collects heading, magnetic health, and optional pure-gyro azimuth streams concurrently.
     * Cancelling the caller coroutine cleanly unregisters all underlying sensor listeners.
     */
    suspend fun collectSensors() = coroutineScope {
        lastGameRotationAzimuthDeg = null
        launch { sensorSource.headingReadings().collect(::onHeadingReading) }
        launch { sensorSource.magneticHealthReports().collect(::onMagneticHealthReport) }
        if (_uiState.value.hasRealGyroscope) {
            launch { sensorSource.gameRotationAzimuthDegrees().collect(::onGameRotationAzimuth) }
        }
    }

    /**
     * Sets the active location (e.g., from a saved location or Stage 5 picker) and updates
     * the Qibla bearing and geomagnetic model expectation.
     */
    fun setLocation(point: GeoPoint, label: String? = null, isManuallyPinned: Boolean = false) {
        if (!point.isValid()) return
        sensorSource.updateLocation(point)
        val bearing = QiblaCalculator.calculate(point)
        _uiState.update { current ->
            val updatedLocation = if (isManuallyPinned) {
                current.locationState.withManualPin(point)
            } else {
                current.locationState.withGpsUpdate(LocationFix(point))
            }
            val nextMode = resolveModeFor(current.copy(locationState = updatedLocation))
            val next = current.copy(
                mode = nextMode,
                locationState = updatedLocation,
                locationLabel = label ?: current.locationLabel,
                bearingResult = bearing,
            )
            applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
        }
    }

    /** Enters Step 1 of the honest **Align manually** flow (no auto-rotation). */
    fun enterManualAlign() {
        isUserManualOverride = true
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            val startingAngle = if (current.mode == QiblaMode.MANUAL_MAP) {
                current.manualMapAngleDeg
            } else {
                current.headingDeg
            }
            current.copy(
                mode = QiblaMode.MANUAL_MAP,
                manualStep = 1,
                manualMapAngleDeg = AngleMath.normalizeDegrees(startingAngle),
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /** Returns to Step 1 from Step 2 while stopping any active pure-gyro guide. */
    fun returnToManualStep1() {
        if (_uiState.value.mode != QiblaMode.MANUAL_MAP) return
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            current.copy(
                manualStep = 1,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /**
     * Rotates the manual street map during Step 1 only.
     * Strictly ignored in Step 2 (whether locked or gyro-guided) and in auto-rotate mode.
     */
    fun onManualMapDrag(deltaDeg: Double) {
        if (!deltaDeg.isFinite()) return
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP || current.manualStep != 1) {
                return@update current
            }
            current.copy(
                manualMapAngleDeg = AngleMath.normalizeDegrees(current.manualMapAngleDeg + deltaDeg),
                isAligned = false,
            )
        }
    }

    /**
     * Locks the aligned map and advances to Step 2 (**Face the arrow**).
     * Keeps [QiblaUiState.isManualGuideActive] strictly `false` until the user opts in.
     */
    fun confirmManualStep1() {
        if (_uiState.value.mode != QiblaMode.MANUAL_MAP) return
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            current.copy(
                manualStep = 2,
                isManualGuideActive = false,
                isAligned = false,
            )
        }
    }

    /**
     * Toggles the optional pure-gyro turn guide in Step 2 of **Align manually**.
     * Strictly a no-op outside Step 2 or when the device lacks a real gyroscope.
     */
    fun toggleManualGyroGuide() {
        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualStep != 2 ||
                !current.hasRealGyroscope
            ) {
                return@update current
            }
            if (current.isManualGuideActive) {
                gyroTurnTracker.reset()
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
                current.copy(
                    isManualGuideActive = false,
                    isAligned = false,
                )
            } else {
                val anchorAngle = AngleMath.normalizeDegrees(current.manualMapAngleDeg)
                val lastGyro = lastGameRotationAzimuthDeg
                if (lastGyro != null && lastGyro.isFinite()) {
                    gyroTurnTracker.anchor(lastGyro, anchorAngle)
                    needsGyroAnchor = false
                } else {
                    gyroTurnTracker.reset()
                    needsGyroAnchor = true
                }
                hasReceivedGyroHeading = false
                val next = current.copy(
                    isManualGuideActive = true,
                    headingDeg = anchorAngle,
                )
                applyAlignmentHysteresis(next, previousAligned = current.isAligned)
            }
        }
    }

    /** Exits manual override and lets [QiblaModeResolver] select the best available mode. */
    fun onBackToAutoRotate() {
        isUserManualOverride = false
        gyroTurnTracker.reset()
        needsGyroAnchor = false
        hasReceivedGyroHeading = false
        _uiState.update { current ->
            val nextMode = resolveModeFor(current)
            val next = current.copy(
                mode = nextMode,
                manualStep = 1,
                isManualGuideActive = false,
                isAligned = false,
            )
            applyAlignmentHysteresis(next, previousAligned = false)
        }
    }

    /** Toggles between OpenFreeMap vector street tiles and online-only Esri satellite imagery. */
    fun toggleSatelliteLayer() {
        _uiState.update { current ->
            val nextLayer = when (current.mapLayerStyle) {
                MapLayerStyle.STREET_VECTOR -> MapLayerStyle.SATELLITE_ONLINE_ONLY
                MapLayerStyle.SATELLITE_ONLINE_ONLY -> MapLayerStyle.STREET_VECTOR
            }
            current.copy(mapLayerStyle = nextLayer)
        }
    }

    /** Opens the animated `?` visual tutorial bottom sheet. */
    fun openHelp() {
        _uiState.update { it.copy(isHelpSheetOpen = true) }
    }

    /** Closes the animated `?` visual tutorial bottom sheet. */
    fun closeHelp() {
        _uiState.update { it.copy(isHelpSheetOpen = false) }
    }

    /**
     * Ingests a fused/AOSP heading reading.
     * Internal so unit tests can drive exact sensor sequences deterministically.
     */
    internal fun onHeadingReading(reading: HeadingReading) {
        if (!reading.trueNorthHeadingDeg.isFinite()) return
        val normalized = AngleMath.normalizeDegrees(reading.trueNorthHeadingDeg)

        _uiState.update { current ->
            val withTilt = current.copy(isTooTilted = reading.isTooTilted)
            if (current.mode != QiblaMode.AUTO_ROTATE_MAP) {
                return@update if (reading.isTooTilted && current.isAligned) {
                    withTilt.copy(isAligned = false)
                } else {
                    withTilt
                }
            }

            val smoothedHeading = if (!hasReceivedAutoHeading) {
                hasReceivedAutoHeading = true
                normalized
            } else {
                AngleMath.circularLowPassFilter(
                    currentDeg = current.headingDeg,
                    targetDeg = normalized,
                    alpha = HEADING_SMOOTHING_ALPHA,
                )
            }

            val next = withTilt.copy(headingDeg = smoothedHeading)
            applyAlignmentHysteresis(next, previousAligned = current.isAligned)
        }
    }

    /**
     * Ingests a magnetometer health report and drops gracefully to **Align manually** if the
     * magnetic field is jammed or unavailable.
     */
    internal fun onMagneticHealthReport(report: MagneticHealthReport) {
        _uiState.update { current ->
            val hasMag = report.health != MagneticHealth.UNAVAILABLE && current.hasMagnetometer
            val updated = current.copy(
                magneticHealth = report.health,
                hasMagnetometer = hasMag,
            )
            val resolvedMode = resolveModeFor(updated)
            if (resolvedMode != current.mode && resolvedMode == QiblaMode.MANUAL_MAP) {
                gyroTurnTracker.reset()
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
                updated.copy(
                    mode = resolvedMode,
                    manualStep = 1,
                    manualMapAngleDeg = AngleMath.normalizeDegrees(current.headingDeg),
                    isManualGuideActive = false,
                    isAligned = false,
                )
            } else if (resolvedMode != current.mode && resolvedMode == QiblaMode.AUTO_ROTATE_MAP) {
                gyroTurnTracker.reset()
                needsGyroAnchor = false
                hasReceivedGyroHeading = false
                val next = updated.copy(
                    mode = resolvedMode,
                    manualStep = 1,
                    isManualGuideActive = false,
                    isAligned = false,
                )
                applyAlignmentHysteresis(next, previousAligned = false, emitHaptic = false)
            } else {
                updated.copy(mode = resolvedMode)
            }
        }
    }

    /**
     * Ingests a magnetometer-free game-rotation-vector azimuth for the opt-in pure-gyro guide.
     */
    internal fun onGameRotationAzimuth(azimuthDeg: Double) {
        if (!azimuthDeg.isFinite()) return
        val normalized = AngleMath.normalizeDegrees(azimuthDeg)
        lastGameRotationAzimuthDeg = normalized

        _uiState.update { current ->
            if (current.mode != QiblaMode.MANUAL_MAP ||
                current.manualStep != 2 ||
                !current.isManualGuideActive ||
                !current.hasRealGyroscope
            ) {
                return@update current
            }

            if (needsGyroAnchor || !gyroTurnTracker.isAnchored) {
                gyroTurnTracker.anchor(normalized, current.manualMapAngleDeg)
                needsGyroAnchor = false
            }

            val tracked = gyroTurnTracker.currentHeadingDeg(normalized) ?: return@update current
            val smoothed = if (!hasReceivedGyroHeading) {
                hasReceivedGyroHeading = true
                tracked
            } else {
                AngleMath.circularLowPassFilter(
                    currentDeg = current.headingDeg,
                    targetDeg = tracked,
                    alpha = HEADING_SMOOTHING_ALPHA,
                )
            }

            val next = current.copy(headingDeg = smoothed)
            applyAlignmentHysteresis(next, previousAligned = current.isAligned)
        }
    }

    private fun resolveModeFor(state: QiblaUiState): QiblaMode = QiblaModeResolver.resolveMode(
        QiblaModeInputs(
            hasMagnetometer = state.hasMagnetometer,
            magneticHealth = state.magneticHealth,
            hasMapTilesOrInternet = hasMapTilesOrInternet,
            hasLocationForMap = true,
            isLocationManuallyPinned = state.locationState.isLocationManuallyPinned,
            isSunUsable = isSunUsable,
            isUserManualOverride = isUserManualOverride,
            isPanPinOpen = false,
        ),
    )

    private fun applyAlignmentHysteresis(
        state: QiblaUiState,
        previousAligned: Boolean,
        emitHaptic: Boolean = true,
    ): QiblaUiState {
        val isGuidanceActive = when (state.mode) {
            QiblaMode.AUTO_ROTATE_MAP -> true
            QiblaMode.MANUAL_MAP -> state.manualStep == 2 && state.isManualGuideActive
            else -> false
        }
        val bearingDeg = (state.bearingResult as? QiblaBearingResult.Bearing)?.degreesFromTrueNorth

        if (!isGuidanceActive || state.isTooTilted || bearingDeg == null) {
            return state.copy(isAligned = false)
        }

        val absDelta = abs(AngleMath.shortestAngleDelta(state.activeHeadingDeg, bearingDeg))
        val nowAligned = if (previousAligned) {
            absDelta <= ALIGN_EXIT_TOLERANCE_DEG
        } else {
            absDelta <= ALIGN_ENTER_TOLERANCE_DEG
        }

        if (emitHaptic && !previousAligned && nowAligned) {
            _hapticEvents.tryEmit(Unit)
        }
        return state.copy(isAligned = nowAligned)
    }

    companion object {
        const val ALIGN_ENTER_TOLERANCE_DEG: Double = 8.0
        const val ALIGN_EXIT_TOLERANCE_DEG: Double = 12.0
        const val HEADING_SMOOTHING_ALPHA: Double = 0.22
    }
}
