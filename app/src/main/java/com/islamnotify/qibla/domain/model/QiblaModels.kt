package com.islamnotify.qibla.domain.model

/**
 * Geographic coordinate pair in WGS-84 decimal degrees.
 */
data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
) {
    /** Returns true when both coordinates are finite, within valid WGS-84 bounds, and not Null Island (0, 0). */
    fun isValid(): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in -90.0..90.0 &&
            longitude in -180.0..180.0 &&
            !(latitude == 0.0 && longitude == 0.0)
}

/**
 * Explicit origin provenance for location estimates and user selections (never inferred from null radius).
 */
enum class LocationProvenance {
    /** Fresh foreground fix returned by the location provider. */
    LIVE,

    /** Last-known cached fix reused from the OS/provider cache. */
    CACHED,

    /** Previously saved automatic location from app storage. */
    SAVED,

    /** Explicitly saved manual pin placed by the user. */
    MANUAL_PIN,

    /** Temporary Manual Map override kept only for the current session. */
    SESSION_OVERRIDE,

    /** Unverified city or search-result center prior to manual refinement. */
    CITY_CENTER,

    /** Fallback default viewport when no position is available. */
    DEFAULT_FALLBACK,
}

/**
 * A single location reading along with optional horizontal accuracy, timestamp, and provenance.
 */
data class LocationFix(
    val point: GeoPoint,
    val accuracyMeters: Float? = null,
    val timestampMillis: Long? = null,
    val provenance: LocationProvenance = LocationProvenance.LIVE,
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

    /** At or within one meter of the Kaaba coordinates. */
    data object AtKaaba : QiblaBearingResult

    /** Within the numerical tolerance of the Kaaba’s exact antipode. */
    data object Antipodal : QiblaBearingResult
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
 * Active presentation/guidance mode selected by the Qibla screen.
 */
enum class QiblaMode {
    MANUAL_MAP,
    PAN_PIN,
    HONEST_COMPASS,
}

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
