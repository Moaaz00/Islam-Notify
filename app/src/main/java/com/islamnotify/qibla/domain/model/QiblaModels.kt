package com.islamnotify.qibla.domain.model

/**
 * Geographic coordinate pair in WGS-84 decimal degrees.
 */
data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
) {
    /** Returns true when both coordinates are finite and within valid WGS-84 bounds. */
    fun isValid(): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0
}

/**
 * A single location reading along with optional horizontal accuracy and timestamp.
 */
data class LocationFix(
    val point: GeoPoint,
    val accuracyMeters: Float? = null,
    val timestampMillis: Long? = null,
)

/**
 * Result of computing the Qibla bearing from a point on Earth.
 */
sealed interface QiblaBearingResult {
    /**
     * Standard great-circle bearing toward the Kaaba.
     *
     * @property degreesFromTrueNorth Clockwise angle from True North normalized to `[0.0, 360.0)`.
     * @property distanceKm Great-circle distance to the Kaaba in kilometers.
     * @property isNearKaaba True when closer than 1 km to the Kaaba, where map/bearing precision is sensitive.
     */
    data class Bearing(
        val degreesFromTrueNorth: Double,
        val distanceKm: Double,
        val isNearKaaba: Boolean,
    ) : QiblaBearingResult

    /** At the exact Kaaba coordinates, closer than 1 meter, or when bearing math yields NaN/Infinity. */
    data object AtKaaba : QiblaBearingResult

    /** Near the antipode of the Kaaba where every great-circle direction is valid. */
    data object Antipodal : QiblaBearingResult
}

/**
 * Sun position in horizontal coordinates at a given instant and location.
 *
 * @property azimuthDegrees Clockwise angle from True North normalized to `[0.0, 360.0)`.
 * @property elevationDegrees Angle above the horizon in `[-90.0, 90.0]`.
 */
data class SolarPosition(
    val azimuthDegrees: Double,
    val elevationDegrees: Double,
)

/**
 * Whether casting a physical shadow can be used to find the Qibla direction.
 */
sealed interface ShadowGuidance {
    /**
     * Usable shadow reading.
     *
     * @property shadowAzimuthDegrees Direction a vertical object's shadow points (strictly opposite the sun).
     * @property sunElevationDegrees Current solar elevation in `(0.0, 80.0]`.
     * @property sunAzimuthDegrees Current solar azimuth in `[0.0, 360.0)`.
     */
    data class Usable(
        val shadowAzimuthDegrees: Double,
        val sunElevationDegrees: Double,
        val sunAzimuthDegrees: Double,
    ) : ShadowGuidance

    /** Sun is at or below the horizon (`elevation <= 0°`), so no shadow is cast. */
    data object SunBelowHorizon : ShadowGuidance

    /** Sun is nearly directly overhead (`elevation > 80°`), so shadows are too short to align reliably. */
    data class SunTooHighOverhead(
        val elevationDegrees: Double,
    ) : ShadowGuidance
}

/**
 * Estimated reliability of the device's magnetometer.
 */
enum class MagneticHealth {
    CLEAN,
    CAUTION,
    JAMMED,
    UNAVAILABLE,
}

/**
 * Active presentation/guidance mode selected by the adaptive fallback hierarchy.
 */
enum class QiblaMode {
    AUTO_ROTATE_MAP,
    MANUAL_MAP,
    PAN_PIN,
    SHADOW_MATCH,
    HONEST_COMPASS,
}

/**
 * Deterministic inputs evaluated by [com.islamnotify.qibla.domain.QiblaModeResolver].
 */
data class QiblaModeInputs(
    val hasMagnetometer: Boolean,
    val magneticHealth: MagneticHealth,
    val hasMapTilesOrInternet: Boolean,
    val hasLocationForMap: Boolean,
    val isLocationManuallyPinned: Boolean,
    val isSunUsable: Boolean,
    val isUserManualOverride: Boolean,
    val isPanPinOpen: Boolean,
    val allowAutoRotateOnCaution: Boolean = false,
    val forceAutoRotate: Boolean = false,
)

/**
 * Tracks the latest GPS fix independently from a user-pinned map location.
 */
data class QiblaLocationState(
    val gpsFix: LocationFix? = null,
    val selectedLocation: GeoPoint? = null,
    val isLocationManuallyPinned: Boolean = false,
) {
    /**
     * Applies a new GPS fix. Always records [gpsFix], and updates [selectedLocation] only when
     * the user has not manually pinned a location.
     */
    fun withGpsUpdate(fix: LocationFix): QiblaLocationState =
        if (isLocationManuallyPinned) {
            copy(gpsFix = fix)
        } else {
            copy(gpsFix = fix, selectedLocation = fix.point)
        }

    /** Pins [point] as the active location so incoming GPS updates will not overwrite it. */
    fun withManualPin(point: GeoPoint): QiblaLocationState =
        copy(selectedLocation = point, isLocationManuallyPinned = true)

    /** Releases any manual pin and snaps [selectedLocation] back to [gpsFix] when one exists. */
    fun recenterOnGps(): QiblaLocationState =
        if (gpsFix != null) {
            copy(selectedLocation = gpsFix.point, isLocationManuallyPinned = false)
        } else {
            this
        }

    /**
     * Returns true when there is no GPS fix, its accuracy is unknown/non-finite/negative, or
     * horizontal accuracy exceeds [thresholdMeters].
     */
    fun isGpsWeak(thresholdMeters: Float = 25f): Boolean {
        val accuracy = gpsFix?.accuracyMeters ?: return true
        return !accuracy.isFinite() || accuracy < 0f || accuracy > thresholdMeters
    }
}
