package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.location.QiblaSearchResult
import com.islamnotify.qibla.data.map.MapLayerStyle
import com.islamnotify.qibla.data.map.QiblaMapConfig
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode

/**
 * Immutable UI state for the unified Qibla screen shell (Stages 4–5).
 */
data class QiblaUiState(
    val mode: QiblaMode = QiblaMode.AUTO_ROTATE_MAP,
    val locationState: QiblaLocationState = QiblaLocationState(),
    val locationLabel: String? = null,
    val bearingResult: QiblaBearingResult? = null,
    val headingDeg: Double = 0.0,
    val isAligned: Boolean = false,
    val isTooTilted: Boolean = false,
    val magneticHealth: MagneticHealth = MagneticHealth.CLEAN,
    val hasRealGyroscope: Boolean = false,
    val hasMagnetometer: Boolean = true,
    val manualStep: Int = 1,
    val manualMapAngleDeg: Double = 0.0,
    val isManualGuideActive: Boolean = false,
    val mapLayerStyle: MapLayerStyle = MapLayerStyle.STREET_VECTOR,
    val isHelpSheetOpen: Boolean = false,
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
) {
    /** True North Qibla bearing in `[0.0, 360.0)` when a valid directional bearing exists. */
    val qiblaBearingDeg: Double?
        get() = (bearingResult as? QiblaBearingResult.Bearing)?.degreesFromTrueNorth

    /**
     * Heading currently displayed by the map camera and True North cardinal ring.
     *
     * Strictly uses `0°` (North-up) in Pan/Pin mode and [manualMapAngleDeg] during manual
     * alignment or locked Step 2 so sensor ticks never move the map behind the user's back.
     */
    val activeHeadingDeg: Double
        get() = when {
            mode == QiblaMode.PAN_PIN -> 0.0
            mode == QiblaMode.MANUAL_MAP && !isManualGuideActive -> manualMapAngleDeg
            else -> headingDeg
        }

    /**
     * Signed shortest angle from [activeHeadingDeg] to Qibla in `(-180.0, 180.0]`.
     * Positive means turn right (clockwise); negative means turn left (counter-clockwise).
     */
    val relativeArrowDeg: Double?
        get() = qiblaBearingDeg?.let { AngleMath.shortestAngleDelta(activeHeadingDeg, it) }

    /** `true` when the user has a valid selected location for rendering the map lens. */
    val hasSelectedLocation: Boolean
        get() = locationState.selectedLocation?.isValid() == true

    /** `true` when a GPS fix exists alongside a manual pin, allowing one-tap recentering. */
    val canRecenterOnGps: Boolean
        get() = locationState.gpsFix != null && locationState.isLocationManuallyPinned

    /** `true` when Pan/Pin should show the calm indoor weak-GPS hint. */
    val showWeakGpsHintInPanPin: Boolean
        get() = isPanPinOpen && locationState.gpsFix != null && locationState.isGpsWeak(25f)
}
