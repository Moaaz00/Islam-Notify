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
import kotlin.math.asin
import kotlin.math.sin

/**
 * Calm, non-blocking, dismissible one-tap suggestions surfaced under Model A
 * ("Suggest & Assist, Never Hijack").
 */
enum class QiblaSuggestion {
    /** Sustained magnetic interference while in Live Compass (offers Align with Map). */
    SWITCH_TO_MANUAL_MAP,

    /** Offline while in a map mode during sunny daytime (offers Sun Shadow). */
    OFFLINE_USE_SHADOW,

    /** Offline while in a map mode at night with a magnetometer (offers Simple Compass). */
    OFFLINE_USE_COMPASS,

    /** Offline while in a map mode with no usable sun and no magnetometer. */
    OFFLINE_LIMITED_MAP,
}

/**
 * Live suitability badge shown inside the `Other ways` method picker bottom sheet.
 */
enum class QiblaMethodBadge {
    READY,
    READY_SUNNY,
    RECOMMENDED_NOW,
    WORKS_NEAR_METAL,
    WORKS_OFFLINE,
    METAL_NEARBY,
    NO_COMPASS_SENSOR,
    SUN_TOO_HIGH,
    DAYTIME_ONLY,
}

/**
 * Resolved display state for one card inside the `Other ways` method picker sheet.
 */
data class QiblaMethodOptionState(
    val mode: QiblaMode,
    val enabled: Boolean,
    val badge: QiblaMethodBadge,
    val isHighlighted: Boolean = false,
    val isCurrent: Boolean = false,
)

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
 * Immutable UI state for the unified Qibla screen shell (Model A: Suggest & Assist, Never Hijack).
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
    val isCompassLocationRefreshing: Boolean = false,
    val compassHeadingLocation: GeoPoint? = null,
    val compassFieldLocation: GeoPoint? = null,
    val compassHeadingHealth: MagneticHealth = MagneticHealth.UNAVAILABLE,
    val compassFieldHealth: MagneticHealth = MagneticHealth.UNAVAILABLE,
    val hasRealGyroscope: Boolean = false,
    val hasMagnetometer: Boolean = true,
    val manualStep: Int = 1,
    val manualMapAngleDeg: Double = 0.0,
    val isManualGuideActive: Boolean = false,
    val isHelpSheetOpen: Boolean = false,
    val isMethodPickerOpen: Boolean = false,
    val suggestion: QiblaSuggestion? = null,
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
    val debugBypassCone: Boolean = false,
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

    /** The field model is anchored to the device, or the user's pin when GPS is absent. */
    val compassReferenceLocation: GeoPoint?
        get() = locationState.gpsFix?.point
            ?: locationState.selectedLocation?.takeIf { locationState.isLocationManuallyPinned }

    val hasCompassLocation: Boolean
        get() = !isCompassLocationRefreshing && hasSelectedLocation && compassReferenceLocation != null

    val isCompassPinTooFar: Boolean
        get() {
            if (!locationState.isLocationManuallyPinned) return false
            val fix = locationState.gpsFix ?: return false
            val pin = locationState.selectedLocation ?: return false
            val accuracyMeters = fix.accuracyMeters?.takeIf { it.isFinite() && it >= 0f } ?: 0f
            val bearing = bearingResult as? QiblaBearingResult.Bearing
            val toleranceKm = maxOf(if (bearing?.isNearKaaba == true) 0.05 else 25.0, accuracyMeters / 1000.0)
            return AngleMath.haversineDistanceKm(fix.point, pin) > toleranceKm
        }

    private val hasCurrentCompassField: Boolean
        get() = compassReferenceLocation != null && compassFieldLocation == compassReferenceLocation

    val hasCurrentCompassHeading: Boolean
        get() = compassReferenceLocation != null && compassHeadingLocation == compassReferenceLocation

    /** Approximate bearing uncertainty from the reported horizontal position accuracy. */
    val compassLocationErrorDeg: Double
        get() {
            if (locationState.isLocationManuallyPinned) return 0.0
            val accuracy = locationState.gpsFix?.accuracyMeters?.takeIf { it.isFinite() && it >= 0f }
            if (bearingResult == QiblaBearingResult.AtKaaba || bearingResult == QiblaBearingResult.Antipodal) {
                return if (accuracy != null && accuracy <= 1f) 0.0 else 180.0
            }
            val bearing = bearingResult as? QiblaBearingResult.Bearing ?: return 0.0
            if (accuracy == null) return if (bearing.isNearKaaba) 180.0 else 0.0
            val distanceRadians = bearing.distanceKm / 6371.0088
            val crossTrackMeters = sin(distanceRadians) * 6_371_008.8
            if (accuracy >= crossTrackMeters) return 180.0
            return Math.toDegrees(asin(accuracy / crossTrackMeters))
        }

    val basicCompassHealth: MagneticHealth
        get() = when {
            !hasMagnetometer || !hasCompassLocation || isCompassPinTooFar || !hasCurrentCompassField ||
                compassFieldHealth == MagneticHealth.UNAVAILABLE -> MagneticHealth.UNAVAILABLE
            magneticHealth == MagneticHealth.JAMMED -> MagneticHealth.JAMMED
            !hasCurrentCompassHeading -> MagneticHealth.UNAVAILABLE
            compassHeadingHealth == MagneticHealth.JAMMED -> MagneticHealth.JAMMED
            magneticHealth == MagneticHealth.CAUTION || compassFieldHealth != MagneticHealth.CLEAN ||
                compassHeadingHealth == MagneticHealth.CAUTION ||
                compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG -> MagneticHealth.CAUTION
            else -> MagneticHealth.CLEAN
        }

    val canShowBasicCompassDirection: Boolean
        get() = (basicCompassHealth == MagneticHealth.CLEAN || basicCompassHealth == MagneticHealth.CAUTION) &&
            compassFieldHealth != MagneticHealth.JAMMED && !isTooTilted &&
            compassLocationErrorDeg < 45.0

    /** Whether a magnetic compass can confirm alignment. */
    val isLiveHeadingTrustworthy: Boolean
        get() = if (mode == QiblaMode.HONEST_COMPASS) {
            basicCompassHealth == MagneticHealth.CLEAN && !isTooTilted
        } else {
            hasMagnetometer && (debugBypassCone || magneticHealth == MagneticHealth.CLEAN)
        }

    /** `true` when Live Compass should render its honest amber/terracotta confidence cone. */
    val showLiveConfidenceCone: Boolean
        get() = mode == QiblaMode.AUTO_ROTATE_MAP &&
            hasMagnetometer &&
            !debugBypassCone &&
            magneticHealth != MagneticHealth.CLEAN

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

    /** Translucent confidence cone half-angle in degrees for Honest Compass / interfered Live Compass. */
    val confidenceConeHalfAngleDeg: Float
        get() = if (mode == QiblaMode.AUTO_ROTATE_MAP && debugBypassCone) {
            0f
        } else {
            QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(
                health = when {
                    mode == QiblaMode.HONEST_COMPASS && !canShowBasicCompassDirection -> MagneticHealth.UNAVAILABLE
                    mode == QiblaMode.HONEST_COMPASS -> basicCompassHealth
                    hasMagnetometer -> magneticHealth
                    else -> MagneticHealth.UNAVAILABLE
                },
                conservativeErrorDeg = maxOf(conservativeErrorDeg ?: 0.0, compassLocationErrorDeg)
                    .takeIf { mode == QiblaMode.HONEST_COMPASS } ?: conservativeErrorDeg,
            )
        }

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
            mode == QiblaMode.HONEST_COMPASS && !canShowBasicCompassDirection -> 0.0
            else -> headingDeg
        }

    /**
     * Signed shortest angle from [activeHeadingDeg] to Qibla in `(-180.0, 180.0]`.
     * Positive means turn right (clockwise); negative means turn left (counter-clockwise).
     * Returns `null` in Honest Compass when the device lacks a magnetometer.
     */
    val relativeArrowDeg: Double?
        get() = when {
            mode == QiblaMode.HONEST_COMPASS && !canShowBasicCompassDirection -> null
            else -> qiblaBearingDeg?.let { AngleMath.shortestAngleDelta(activeHeadingDeg, it) }
        }

    /** `true` when the user has a valid selected location for rendering the map lens. */
    val hasSelectedLocation: Boolean
        get() = locationState.selectedLocation?.isValid() == true

    /** `true` when a GPS fix exists alongside a manual pin, allowing one-tap recentering. */
    val canRecenterOnGps: Boolean
        get() = locationState.gpsFix != null && locationState.isLocationManuallyPinned

    /** `true` when the main lens should show a quiet weak-GPS chip (fine permission granted). */
    val showWeakGpsChip: Boolean
        get() = !isPanPinOpen &&
            hasSelectedLocation &&
            !locationState.isLocationManuallyPinned &&
            hasFineLocationPermission &&
            locationState.gpsFix != null &&
            locationState.isGpsWeak(25f)

    /** `true` when the main lens should show a quiet approximate-location chip (coarse only). */
    val showApproximateLocationChip: Boolean
        get() = !isPanPinOpen &&
            hasSelectedLocation &&
            !locationState.isLocationManuallyPinned &&
            !hasFineLocationPermission &&
            locationState.gpsFix != null

    /** `true` when Pan/Pin should show the calm indoor weak-GPS hint (fine permission granted). */
    val showWeakGpsHintInPanPin: Boolean
        get() = isPanPinOpen &&
            hasFineLocationPermission &&
            locationState.gpsFix != null &&
            locationState.isGpsWeak(25f)

    /** `true` when Pan/Pin should clarify that only Approximate location permission is granted. */
    val showApproximateLocationHintInPanPin: Boolean
        get() = isPanPinOpen && !hasFineLocationPermission && locationState.gpsFix != null

    /** Live availability & badge states for all 4 methods inside the `Other ways` sheet. */
    fun methodOptions(): List<QiblaMethodOptionState> {
        val isInterfered = magneticHealth == MagneticHealth.CAUTION ||
            magneticHealth == MagneticHealth.JAMMED ||
            magneticHealth == MagneticHealth.UNAVAILABLE
        val liveCompassOption = QiblaMethodOptionState(
            mode = QiblaMode.AUTO_ROTATE_MAP,
            enabled = hasMagnetometer,
            badge = when {
                !hasMagnetometer -> QiblaMethodBadge.NO_COMPASS_SENSOR
                isInterfered && !debugBypassCone -> QiblaMethodBadge.METAL_NEARBY
                else -> QiblaMethodBadge.READY
            },
            isCurrent = mode == QiblaMode.AUTO_ROTATE_MAP,
        )
        val isBasicCompassInterfered = if (mode == QiblaMode.HONEST_COMPASS) {
            basicCompassHealth == MagneticHealth.CAUTION || basicCompassHealth == MagneticHealth.JAMMED
        } else {
            isInterfered
        }
        val recommendManual = !hasMagnetometer || isBasicCompassInterfered
        val manualMapOption = QiblaMethodOptionState(
            mode = QiblaMode.MANUAL_MAP,
            enabled = true,
            badge = if (recommendManual) QiblaMethodBadge.RECOMMENDED_NOW else QiblaMethodBadge.WORKS_NEAR_METAL,
            isHighlighted = recommendManual,
            isCurrent = mode == QiblaMode.MANUAL_MAP,
        )
        val shadowEnabled = hasSelectedLocation && isSunUsable
        val shadowOption = QiblaMethodOptionState(
            mode = QiblaMode.SHADOW_MATCH,
            enabled = shadowEnabled,
            badge = when {
                shadowEnabled -> QiblaMethodBadge.READY_SUNNY
                isSunTooHigh -> QiblaMethodBadge.SUN_TOO_HIGH
                else -> QiblaMethodBadge.DAYTIME_ONLY
            },
            isCurrent = mode == QiblaMode.SHADOW_MATCH,
        )
        val simpleCompassOption = QiblaMethodOptionState(
            mode = QiblaMode.HONEST_COMPASS,
            enabled = hasMagnetometer,
            badge = when {
                !hasMagnetometer -> QiblaMethodBadge.NO_COMPASS_SENSOR
                isBasicCompassInterfered -> QiblaMethodBadge.METAL_NEARBY
                else -> QiblaMethodBadge.WORKS_OFFLINE
            },
            isCurrent = mode == QiblaMode.HONEST_COMPASS,
        )
        return listOf(liveCompassOption, manualMapOption, shadowOption, simpleCompassOption)
    }
}
