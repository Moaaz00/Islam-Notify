package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.map.MapLayerStyle
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import com.islamnotify.qibla.domain.model.QiblaLocationState
import com.islamnotify.qibla.domain.model.QiblaMode

/**
 * Immutable UI state for the unified Qibla screen shell (Stage 4).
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
) {
    /** True North Qibla bearing in `[0.0, 360.0)` when a valid directional bearing exists. */
    val qiblaBearingDeg: Double?
        get() = (bearingResult as? QiblaBearingResult.Bearing)?.degreesFromTrueNorth

    /**
     * Heading currently displayed by the map camera and True North cardinal ring.
     *
     * Strictly uses [manualMapAngleDeg] during manual alignment or locked Step 2 so sensor ticks
     * never move the map behind the user's back.
     */
    val activeHeadingDeg: Double
        get() = when {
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
}
