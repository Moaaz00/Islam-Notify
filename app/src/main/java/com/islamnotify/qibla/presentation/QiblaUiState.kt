package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode
import com.islamnotify.qibla.domain.model.ShadowGuidance
import com.islamnotify.qibla.domain.sensor.HeadingProviderType

/**
 * Calm inline feedback messages surfaced after explicit user actions (e.g. "Back to auto-rotate"
 * while magnetic interference is still present).
 */
enum class QiblaFeedbackBanner {
    INTERFERENCE_STILL_NEARBY,
}

/**
 * Live sensor/location telemetry rendered strictly in debuggable builds inside the collapsible
 * Debug card.
 */
data class QiblaDebugTelemetry(
    val provider: HeadingProviderType = HeadingProviderType.NONE,
    val measuredMicroTesla: Double? = null,
    val expectedMicroTesla: Double? = null,
    val inclinationErrorDeg: Double? = null,
    val magneticHealth: MagneticHealth = MagneticHealth.CLEAN,
    val healthReasons: List<String> = emptyList(),
    val gpsAccuracyMeters: Float? = null,
    val hasFineLocation: Boolean = false,
    val hasRealGyroscope: Boolean = false,
)

/**
 * Immutable UI state for the unified Qibla screen shell (Stages 4–6).
 */
data class QiblaUiState(
    val mode: QiblaMode = QiblaMode.AUTO_ROTATE_MAP,
    val locationState: QiblaLocationState = QiblaLocationState(),
    val locationLabel: String? = null,
    val bearingResult: QiblaBearingResult? = null,
    val headingDeg: Double = 0.0,
    val conservativeErrorDeg: Double? = null,
    val isAligned: Boolean = false,
    val isTooTilted: Boolean = false,
    val magneticHealth: MagneticHealth = MagneticHealth.CLEAN,
    val hasRealGyroscope: Boolean = false,
    val hasMagnetometer: Boolean = true,
    val manualStep: Int = 1,
    val manualMapAngleDeg: Double = 0.0,
    val isManualGuideActive: Boolean = false,
    val isHelpSheetOpen: Boolean = false,
    val wasAutoDroppedForInterference: Boolean = false,
    val feedbackBanner: QiblaFeedbackBanner? = null,
    // Stage 5: Pan/Pin mode + Search-on-Submit state
    val isPanPinOpen: Boolean = false,
    val pendingPinLocation: GeoPoint? = null,
    val pendingPinLabel: String? = null,
    val panPinZoom: Double = QiblaMapConfig.DEFAULT_ZOOM,
    val panPinCameraMoveToken: Int = 0,
    val isPinDragging: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<QiblaSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val hasSearched: Boolean = false,
    val isSearchOfflineFallback: Boolean = false,
    val hasFineLocationPermission: Boolean = false,
    // Stage 6: Offline fallbacks (Shadow Match + Honest Compass)
    val shadowGuidance: ShadowGuidance? = null,
    val hasMapTilesOrInternet: Boolean = true,
    // Debug-only controls & live telemetry (never displayed in release builds)
    val debugForceAutoRotate: Boolean = false,
    val debugTelemetry: QiblaDebugTelemetry = QiblaDebugTelemetry(),
) {
    /** True North Qibla bearing in `[0.0, 360.0)` when a valid directional bearing exists. */
    val qiblaBearingDeg: Double?
        get() = (bearingResult as? QiblaBearingResult.Bearing)?.degreesFromTrueNorth

    /** `true` when sunlight produces a usable cast shadow (`0° < elevation <= 80°`). */
    val isSunUsable: Boolean
        get() = shadowGuidance is ShadowGuidance.Usable

    /** `true` when the sun is nearly overhead (`elevation > 80°`), making shadows too short. */
    val isSunTooHigh: Boolean
        get() = shadowGuidance is ShadowGuidance.SunTooHighOverhead

    /**
     * Angle (relative to screen top = Qibla `0°`) where the gray shadow guide line sits in
     * [QiblaMode.SHADOW_MATCH]. `null` when sun is not usable or bearing is unavailable.
     */
    val shadowGuideAngleDeg: Double?
        get() {
            val bearing = qiblaBearingDeg ?: return null
            val usable = shadowGuidance as? ShadowGuidance.Usable ?: return null
            return QiblaFallbackMath.shadowGuideAngleDeg(bearing, usable.shadowAzimuthDegrees)
        }

    /**
     * Angle (relative to screen top = Qibla `0°`) where the sun indicator sits in
     * [QiblaMode.SHADOW_MATCH] (strictly opposite the shadow line).
     */
    val sunIconAngleDeg: Double?
        get() {
            val bearing = qiblaBearingDeg ?: return null
            val usable = shadowGuidance as? ShadowGuidance.Usable ?: return null
            return QiblaFallbackMath.sunIconAngleDeg(bearing, usable.sunAzimuthDegrees)
        }

    /** Translucent confidence cone half-angle in degrees for [QiblaMode.HONEST_COMPASS]. */
    val confidenceConeHalfAngleDeg: Float
        get() = QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(
            health = if (hasMagnetometer) magneticHealth else MagneticHealth.UNAVAILABLE,
            conservativeErrorDeg = conservativeErrorDeg,
        )

    /**
     * Heading currently displayed by the map camera and True North cardinal ring.
     *
     * Strictly uses `0°` (North-up) in Pan/Pin mode, [manualMapAngleDeg] during manual alignment
     * or locked Step 2, and [qiblaBearingDeg] in Shadow Match (so Qibla arrow points straight up).
     */
    val activeHeadingDeg: Double
        get() = when {
            mode == QiblaMode.PAN_PIN -> 0.0
            mode == QiblaMode.MANUAL_MAP && !isManualGuideActive -> manualMapAngleDeg
            mode == QiblaMode.SHADOW_MATCH -> qiblaBearingDeg ?: 0.0
            mode == QiblaMode.HONEST_COMPASS && !hasMagnetometer -> 0.0
            else -> headingDeg
        }

    /**
     * Signed shortest angle from [activeHeadingDeg] to Qibla in `(-180.0, 180.0]`.
     * Positive means turn right (clockwise); negative means turn left (counter-clockwise).
     * Returns `null` in Honest Compass when the device lacks a magnetometer.
     */
    val relativeArrowDeg: Double?
        get() = when {
            mode == QiblaMode.HONEST_COMPASS &&
                (!hasMagnetometer || magneticHealth == MagneticHealth.UNAVAILABLE) -> null
            else -> qiblaBearingDeg?.let { AngleMath.shortestAngleDelta(activeHeadingDeg, it) }
        }

    /** `true` when the user has a valid selected location for rendering the map lens. */
    val hasSelectedLocation: Boolean
        get() = locationState.selectedLocation?.isValid() == true

    /** `true` when a GPS fix exists alongside a manual pin, allowing one-tap recentering. */
    val canRecenterOnGps: Boolean
        get() = locationState.gpsFix != null && locationState.isLocationManuallyPinned

    /** `true` when Pan/Pin should show the calm indoor weak-GPS hint (fine permission granted). */
    val showWeakGpsHintInPanPin: Boolean
        get() = isPanPinOpen &&
            hasFineLocationPermission &&
            locationState.gpsFix != null &&
            locationState.isGpsWeak(25f)

    /** `true` when Pan/Pin should clarify that only Approximate location permission is granted. */
    val showApproximateLocationHintInPanPin: Boolean
        get() = isPanPinOpen && !hasFineLocationPermission && locationState.gpsFix != null
}
