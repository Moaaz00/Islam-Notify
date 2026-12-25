package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.math.QiblaCalculator
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationProvenance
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
    val isCritical: Boolean = false,
)

/**
 * Single source of truth for the continuous Manual Map interaction.
 */
enum class ManualMapStage {
    EXPLORE,
    ALIGN,
    LOCKED,
}

/**
 * The four visible screens of the Manual Map guide, derived from [ManualMapStage] and
 * [QiblaUiState.isManualFaceActive].
 */
enum class ManualMapScreen(val stepNumber: Int) {
    LOCATION(1),
    CHOOSE(2),
    FACE(3),
    QIBLA(4),
}

/**
 * Presentation mode for the Choose (Screen 2) and Face (Screen 3) prompts.
 */
enum class ManualAlignmentMode {
    INITIAL,
    EXACT_POINT,
    MANUAL,
}

/**
 * Non-blocking warning or rejection reason for a landmark tap or advancement check in Manual Map.
 */
enum class ManualLandmarkWarning {
    REJECTED_INVALID,
    INVALID_ORIGIN,
    INVALID_DIRECTION,
}

/**
 * Load state for the Manual Map vector tiles & style (distinguishes sparse valid maps from errors).
 */
enum class ManualMapLoadState {
    LOADING,
    LOADED,
    INCOMPLETE_TIMEOUT,
    FAILED,
}

/**
 * Active unified location mode shared across Compass, Manual Map, and all fallback modes.
 */
enum class ActiveLocationMode {
    GPS,
    PINNED,
    ONE_TIME,
    NONE,
}

/**
 * Draft mode selected inside the unified Location Picker before the user confirms or cancels.
 */
enum class LocationPickerDraftMode {
    GPS,
    PINNED,
    ONE_TIME,
}

/**
 * Single unified GPS accuracy tier shared across Compass, Manual Map, and Location Picker.
 */
enum class LocationAccuracyTier {
    EXACT,
    WEAK_INDOOR,
    APPROXIMATE,
    BEARING_UNRELIABLE,
    UNAVAILABLE,
}

/**
 * Result state for an explicit foreground-only location refresh (e.g., tapping GPS in Location Picker).
 */
enum class ManualLocationRefreshStatus {
    IDLE,
    REFRESHING,
    NO_PERMISSION,
    APPROXIMATE_ONLY,
    TIMEOUT,
    UNAVAILABLE,
}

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
    val isInitialLocationLoading: Boolean = false,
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
    // Trial 1A: dedicated browsable Manual Map camera & expand state (kept separate from Compass)
    val manualMapCameraTarget: GeoPoint? = null,
    val manualMapZoom: Double = QiblaMapConfig.MANUAL_MAP_INITIAL_ZOOM,
    val manualMapCameraBearingDeg: Double = 0.0,
    val manualMapCameraMoveToken: Int = 0,
    val isManualMapExpanded: Boolean = false,
    val isManualMapAligning: Boolean = false,
    val manualMapAlignedOrigin: GeoPoint? = null,
    // Trial 1B: location provenance, temporary session override, and draft pin editing
    val sessionOriginOverride: GeoPoint? = null,
    val sessionOriginLabel: String? = null,
    val isManualDraftEditing: Boolean = false,
    val manualDraftLocation: GeoPoint? = null,
    val manualDraftLabel: String? = null,
    val manualDraftProvenance: LocationProvenance? = null,
    val manualLocationRefreshStatus: ManualLocationRefreshStatus = ManualLocationRefreshStatus.IDLE,
    // Trial 1C: map data visibility, road inspection, load failure and retry
    val manualMapLoadState: ManualMapLoadState = ManualMapLoadState.LOADING,
    val manualMapRetryToken: Int = 0,
    val inspectedRoadName: String? = null,
    val hasInspectedUnnamedRoad: Boolean = false,
    // Trial 2B / Four-screen guide: continuous point-and-align single source of truth
    val manualMapStage: ManualMapStage = ManualMapStage.EXPLORE,
    val isManualFaceActive: Boolean = false,
    val hasManualAlignmentInteraction: Boolean = false,
    val manualAlignmentMode: ManualAlignmentMode = ManualAlignmentMode.INITIAL,
    val isManualChooseGuidanceDialogOpen: Boolean = false,
    val manualMapExploreCameraTarget: GeoPoint? = null,
    val manualMapAlignCameraTarget: GeoPoint? = null,
    val manualMapFrozenOriginProvenance: LocationProvenance? = null,
    val manualMapFrozenOriginGpsAccuracyMeters: Float? = null,
    val manualMapPendingCommandId: Int = 0,
    val manualMapPendingBearingTargetDeg: Double? = null,
    val manualMapPendingAnimate: Boolean = false,
    val manualMapNudgeTiltDeg: Float = 0f,
    val manualMapNudgePulseToken: Int = 0,
    val manualMapDesiredBearingDeg: Double = 0.0,
    val manualMapSettledBearingDeg: Double = 0.0,
    val isManualCameraSettled: Boolean = true,
    val manualLandmarkPoint: GeoPoint? = null,
    val isManualLandmarkAlignedToTop: Boolean = false,
    val manualLandmarkWarning: ManualLandmarkWarning? = null,
    val manualMapRejectedKeptPrevious: Boolean = false,
    val manualDidFlip180: Boolean = false,
    val manualLandmarkSearchQuery: String = "",
    val manualLandmarkSearchResults: List<QiblaSearchResult> = emptyList(),
    val isManualLandmarkSearching: Boolean = false,
    val hasManualLandmarkSearched: Boolean = false,
    val isManualLandmarkSearchOfflineFallback: Boolean = false,
    val isManualMapOpenedFromCompass: Boolean = false,
    val isHelpSheetOpen: Boolean = false,
    val helpInitialStepIndex: Int = 0,
    val isMethodPickerOpen: Boolean = false,
    val suggestion: QiblaSuggestion? = null,
    // Stage 5: Unified Location Picker (Pan/Pin + Pin/Unpin + GPS + Search-on-Submit)
    val isPanPinOpen: Boolean = false,
    val pendingPinLocation: GeoPoint? = null,
    val pendingPinLabel: String? = null,
    val panPinDraftMode: LocationPickerDraftMode = LocationPickerDraftMode.GPS,
    val panPinDraftWillClearPin: Boolean = false,
    val panPinGpsFeedback: ManualLocationRefreshStatus = ManualLocationRefreshStatus.IDLE,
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
) {
    /** Single derived visible screen of the four-screen Manual Map guide. */
    val manualMapScreen: ManualMapScreen
        get() = when {
            manualMapStage == ManualMapStage.EXPLORE -> ManualMapScreen.LOCATION
            manualMapStage == ManualMapStage.LOCKED -> ManualMapScreen.QIBLA
            isManualFaceActive -> ManualMapScreen.FACE
            else -> ManualMapScreen.CHOOSE
        }

    /** Single source of truth for the active location across ALL Qibla modes (`oneTime > savedPin > liveGps`). */
    val activeLocationPoint: GeoPoint?
        get() = sessionOriginOverride?.takeIf { it.isValid() }
            ?: locationState.selectedLocation?.takeIf { it.isValid() }

    /** Single source of truth for the active location mode across ALL Qibla modes. */
    val activeLocationMode: ActiveLocationMode
        get() = when {
            sessionOriginOverride?.isValid() == true -> ActiveLocationMode.ONE_TIME
            locationState.isLocationManuallyPinned && locationState.selectedLocation?.isValid() == true ->
                ActiveLocationMode.PINNED
            locationState.selectedLocation?.isValid() == true -> ActiveLocationMode.GPS
            else -> ActiveLocationMode.NONE
        }

    /** Single source of truth for the resolved city/place name across ALL Qibla modes. */
    val activeLocationLabel: String?
        get() = when (activeLocationMode) {
            ActiveLocationMode.ONE_TIME -> sessionOriginLabel?.trim()?.takeIf { it.isNotEmpty() }
            ActiveLocationMode.PINNED, ActiveLocationMode.GPS -> locationLabel?.trim()?.takeIf { it.isNotEmpty() }
            ActiveLocationMode.NONE -> null
        }

    /** Effective Manual Map Qibla origin (`O`): delegates directly to the unified [activeLocationPoint]. */
    val effectiveManualOrigin: GeoPoint?
        get() = activeLocationPoint

    /** Explicit provenance of [effectiveManualOrigin] (never inferred solely from null accuracy). */
    val effectiveManualOriginProvenance: LocationProvenance?
        get() = when {
            sessionOriginOverride?.isValid() == true -> LocationProvenance.SESSION_OVERRIDE
            locationState.isLocationManuallyPinned && locationState.selectedLocation?.isValid() == true ->
                LocationProvenance.MANUAL_PIN
            locationState.gpsFix != null &&
                locationState.selectedLocation == locationState.gpsFix.point ->
                locationState.gpsFix.provenance
            locationState.selectedLocation?.isValid() == true -> LocationProvenance.SAVED
            else -> null
        }

    /** True only when an explicit user/device origin exists (never true for fallback viewport). */
    val hasConfirmedManualOrigin: Boolean
        get() = effectiveManualOrigin != null &&
            effectiveManualOriginProvenance != LocationProvenance.CITY_CENTER &&
            effectiveManualOriginProvenance != LocationProvenance.DEFAULT_FALLBACK

    /** Qibla bearing computed strictly from [effectiveManualOrigin] in Manual Map. */
    val effectiveManualBearingResult: QiblaBearingResult?
        get() = when {
            mode == QiblaMode.MANUAL_MAP && isManualMapAligning && manualMapAlignedOrigin?.isValid() == true ->
                QiblaCalculator.calculate(manualMapAlignedOrigin)
            mode == QiblaMode.MANUAL_MAP && sessionOriginOverride?.isValid() == true ->
                QiblaCalculator.calculate(sessionOriginOverride)
            else -> bearingResult
        }

    /** True when Choose has valid origin, finite settled bearing, and a directional Qibla bearing. */
    val canAdvanceFromManualChoose: Boolean
        get() = hasConfirmedManualOrigin &&
            (manualMapAlignedOrigin?.isValid() == true) &&
            manualMapAngleDeg.isFinite() &&
            effectiveManualBearingResult is QiblaBearingResult.Bearing

    /** True when Screen 2 Next should render in the pale green awaiting-interaction state. */
    val isManualChooseNextAwaitingInteraction: Boolean
        get() = manualMapScreen == ManualMapScreen.CHOOSE &&
            canAdvanceFromManualChoose &&
            isManualCameraSettled &&
            !isManualChooseGuidanceDialogOpen &&
            !hasManualAlignmentInteraction

    /** True North Qibla bearing in `[0.0, 360.0)` when a valid directional bearing exists. */
    val qiblaBearingDeg: Double?
        get() = (effectiveManualBearingResult as? QiblaBearingResult.Bearing)?.degreesFromTrueNorth

    /** `true` when sunlight produces a usable cast shadow (`0° < elevation <= 80°`). */
    val isSunUsable: Boolean
        get() = shadowGuidance is ShadowGuidance.Usable

    /** `true` when the sun is nearly overhead (`elevation > 80°`), making shadows too short. */
    val isSunTooHigh: Boolean
        get() = shadowGuidance is ShadowGuidance.SunTooHighOverhead

    /** The field model is anchored to the device GPS, or the user's pinned/one-time spot when GPS is absent. */
    val compassReferenceLocation: GeoPoint?
        get() = locationState.gpsFix?.point
            ?: sessionOriginOverride?.takeIf { it.isValid() }
            ?: locationState.selectedLocation?.takeIf { locationState.isLocationManuallyPinned }

    val hasCompassLocation: Boolean
        get() = !isInitialLocationLoading && !isCompassLocationRefreshing && hasSelectedLocation && compassReferenceLocation != null

    private val hasCurrentCompassField: Boolean
        get() = compassReferenceLocation != null && compassFieldLocation == compassReferenceLocation

    val hasCurrentCompassHeading: Boolean
        get() = compassReferenceLocation != null && compassHeadingLocation == compassReferenceLocation

    /** Approximate bearing uncertainty from the reported horizontal position accuracy. */
    val compassLocationErrorDeg: Double
        get() {
            if (activeLocationMode == ActiveLocationMode.PINNED || activeLocationMode == ActiveLocationMode.ONE_TIME) {
                return 0.0
            }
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

    /** Unified GPS accuracy tier shared across Compass, Manual Map, and Location Picker. */
    val locationAccuracyTier: LocationAccuracyTier
        get() = when {
            activeLocationMode == ActiveLocationMode.PINNED ||
                activeLocationMode == ActiveLocationMode.ONE_TIME -> LocationAccuracyTier.EXACT
            activeLocationMode == ActiveLocationMode.NONE -> LocationAccuracyTier.UNAVAILABLE
            compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG ->
                LocationAccuracyTier.BEARING_UNRELIABLE
            !hasFineLocationPermission && locationState.gpsFix != null ->
                LocationAccuracyTier.APPROXIMATE
            hasFineLocationPermission && locationState.gpsFix != null &&
                locationState.isGpsWeak(QiblaViewModel.WEAK_INDOOR_GPS_THRESHOLD_METERS) ->
                LocationAccuracyTier.WEAK_INDOOR
            else -> LocationAccuracyTier.EXACT
        }

    /** True when the sole reason [basicCompassHealth] is CAUTION is location uncertainty (not magnetic interference). */
    val isCompassLocationOnlyCaution: Boolean
        get() = compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG &&
            magneticHealth == MagneticHealth.CLEAN &&
            compassFieldHealth == MagneticHealth.CLEAN &&
            compassHeadingHealth == MagneticHealth.CLEAN

    val basicCompassHealth: MagneticHealth
        get() = when {
            !hasMagnetometer || !hasCompassLocation || !hasCurrentCompassField ||
                compassFieldHealth == MagneticHealth.UNAVAILABLE -> MagneticHealth.UNAVAILABLE
            magneticHealth == MagneticHealth.JAMMED || compassFieldHealth == MagneticHealth.JAMMED ->
                MagneticHealth.JAMMED
            !hasCurrentCompassHeading -> MagneticHealth.UNAVAILABLE
            compassHeadingHealth == MagneticHealth.JAMMED -> MagneticHealth.JAMMED
            magneticHealth == MagneticHealth.CAUTION || compassFieldHealth != MagneticHealth.CLEAN ||
                compassHeadingHealth == MagneticHealth.CAUTION ||
                compassLocationErrorDeg > QiblaViewModel.ALIGN_ENTER_TOLERANCE_DEG -> MagneticHealth.CAUTION
            else -> MagneticHealth.CLEAN
        }

    /**
     * True when Basic Compass has a valid live heading & field to render on the dial.
     * Remains `true` while tilted so the arrow, confidence cone, and cardinal ring stay calmly
     * frozen underneath the frosted tilt overlay instead of unmounting or snapping North.
     */
    val hasLiveBasicCompassDial: Boolean
        get() = hasMagnetometer && hasCompassLocation && hasCurrentCompassHeading &&
            hasCurrentCompassField && compassFieldHealth != MagneticHealth.UNAVAILABLE &&
            compassLocationErrorDeg < 45.0

    val canShowBasicCompassDirection: Boolean
        get() = hasLiveBasicCompassDial && !isTooTilted

    /** Whether a magnetic compass can confirm alignment. */
    val isLiveHeadingTrustworthy: Boolean
        get() = if (mode == QiblaMode.HONEST_COMPASS) {
            basicCompassHealth == MagneticHealth.CLEAN && !isTooTilted
        } else {
            hasMagnetometer && magneticHealth == MagneticHealth.CLEAN
        }

    /** `true` when Live Compass should render its honest amber/terracotta confidence cone. */
    val showLiveConfidenceCone: Boolean
        get() = mode == QiblaMode.AUTO_ROTATE_MAP &&
            hasMagnetometer &&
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
        get() = QiblaFallbackMath.computeConfidenceConeHalfAngleDeg(
            health = when {
                mode == QiblaMode.HONEST_COMPASS && !hasLiveBasicCompassDial -> MagneticHealth.UNAVAILABLE
                mode == QiblaMode.HONEST_COMPASS -> basicCompassHealth
                hasMagnetometer -> magneticHealth
                else -> MagneticHealth.UNAVAILABLE
            },
            conservativeErrorDeg = maxOf(conservativeErrorDeg ?: 0.0, compassLocationErrorDeg)
                .takeIf { mode == QiblaMode.HONEST_COMPASS } ?: conservativeErrorDeg,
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
            mode == QiblaMode.HONEST_COMPASS && !hasLiveBasicCompassDial -> 0.0
            else -> headingDeg
        }

    /**
     * Signed shortest angle from [activeHeadingDeg] to Qibla in `(-180.0, 180.0]`.
     * Positive means turn right (clockwise); negative means turn left (counter-clockwise).
     * Returns `null` in Honest Compass when the device lacks a magnetometer.
     */
    val relativeArrowDeg: Double?
        get() = when {
            mode == QiblaMode.HONEST_COMPASS && !hasLiveBasicCompassDial -> null
            else -> qiblaBearingDeg?.let { AngleMath.shortestAngleDelta(activeHeadingDeg, it) }
        }

    /** `true` when the user has a valid active location (one-time, pinned, or GPS). */
    val hasSelectedLocation: Boolean
        get() = activeLocationPoint != null

    /** `true` when a GPS fix exists alongside a manual pin, allowing one-tap recentering. */
    val canRecenterOnGps: Boolean
        get() = locationState.gpsFix != null &&
            (locationState.isLocationManuallyPinned || sessionOriginOverride?.isValid() == true)

    /** `true` when the main lens should show a quiet weak-GPS chip (fine permission granted). */
    val showWeakGpsChip: Boolean
        get() = !isPanPinOpen &&
            hasSelectedLocation &&
            activeLocationMode == ActiveLocationMode.GPS &&
            hasFineLocationPermission &&
            locationState.gpsFix != null &&
            locationState.isGpsWeak(QiblaViewModel.WEAK_INDOOR_GPS_THRESHOLD_METERS)

    /** `true` when the main lens should show a quiet approximate-location chip (coarse only). */
    val showApproximateLocationChip: Boolean
        get() = !isPanPinOpen &&
            hasSelectedLocation &&
            activeLocationMode == ActiveLocationMode.GPS &&
            !hasFineLocationPermission &&
            locationState.gpsFix != null

    /** Passive GPS accuracy banners are intentionally omitted inside the Location Picker itself. */
    val showWeakGpsHintInPanPin: Boolean
        get() = false

    /** Passive GPS accuracy banners are intentionally omitted inside the Location Picker itself. */
    val showApproximateLocationHintInPanPin: Boolean
        get() = false

    /** Live availability & badge states for v1 methods inside the `Other ways` sheet. */
    fun methodOptions(): List<QiblaMethodOptionState> {
        val compassHealth = if (mode == QiblaMode.HONEST_COMPASS) {
            basicCompassHealth
        } else {
            magneticHealth
        }
        val isBasicCompassInterfered = compassHealth == MagneticHealth.CAUTION ||
            compassHealth == MagneticHealth.JAMMED ||
            (mode != QiblaMode.HONEST_COMPASS && compassHealth == MagneticHealth.UNAVAILABLE)
        val isBasicCompassJammed = compassHealth == MagneticHealth.JAMMED
        val recommendManual = !hasMagnetometer || isBasicCompassInterfered
        val compassOption = QiblaMethodOptionState(
            mode = QiblaMode.HONEST_COMPASS,
            enabled = hasMagnetometer,
            badge = when {
                !hasMagnetometer -> QiblaMethodBadge.NO_COMPASS_SENSOR
                isBasicCompassInterfered -> QiblaMethodBadge.METAL_NEARBY
                else -> QiblaMethodBadge.READY
            },
            isCurrent = mode == QiblaMode.HONEST_COMPASS,
            isCritical = isBasicCompassJammed,
        )
        val manualMapOption = QiblaMethodOptionState(
            mode = QiblaMode.MANUAL_MAP,
            enabled = true,
            badge = if (recommendManual) QiblaMethodBadge.RECOMMENDED_NOW else QiblaMethodBadge.WORKS_NEAR_METAL,
            isHighlighted = recommendManual,
            isCurrent = mode == QiblaMode.MANUAL_MAP,
        )
        return listOf(compassOption, manualMapOption)
    }
}
