package com.islamnotify.qibla.domain.math

import com.islamnotify.qibla.domain.model.GeoPoint
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure circular angle arithmetic and spherical distance helpers.
 */
object AngleMath {
    /** IUGG mean Earth radius in kilometers. */
    private const val EARTH_RADIUS_KM = 6371.0088

    /** Normalizes [deg] into the half-open interval `[0.0, 360.0)`. */
    fun normalizeDegrees(deg: Double): Double {
        if (!deg.isFinite()) return Double.NaN
        val mod = deg % 360.0
        val normalized = if (mod < 0.0) mod + 360.0 else mod
        return if (normalized >= 360.0 || normalized == 0.0) 0.0 else normalized
    }

    /** Normalizes [deg] into the half-open signed interval `(-180.0, 180.0]`. */
    fun normalizeSignedDegrees(deg: Double): Double {
        val normalized = normalizeDegrees(deg)
        if (!normalized.isFinite()) return Double.NaN
        return if (normalized > 180.0) normalized - 360.0 else normalized
    }

    /**
     * Returns the signed shortest angular difference from [fromDeg] to [toDeg] in `(-180.0, 180.0]`.
     *
     * For example, `358° -> 2°` returns `+4.0`, and `2° -> 358°` returns `-4.0`.
     */
    fun shortestAngleDelta(fromDeg: Double, toDeg: Double): Double =
        normalizeSignedDegrees(toDeg - fromDeg)

    /**
     * Exponential low-pass filter on a circle, preventing wrap-around jumps across `0°/360°`.
     *
     * @param alpha Smoothing factor in `[0.0, 1.0]` (`0.0` keeps [currentDeg], `1.0` jumps to [targetDeg]).
     */
    fun circularLowPassFilter(
        currentDeg: Double,
        targetDeg: Double,
        alpha: Double,
    ): Double {
        require(alpha in 0.0..1.0) { "alpha must be in [0.0, 1.0], was $alpha" }
        val delta = shortestAngleDelta(currentDeg, targetDeg)
        return normalizeDegrees(currentDeg + alpha * delta)
    }

    /**
     * Returns true when [headingDeg] is within [toleranceDeg] of [targetDeg] along the shortest arc.
     */
    fun isWithinTolerance(
        headingDeg: Double,
        targetDeg: Double,
        toleranceDeg: Double,
    ): Boolean {
        if (!headingDeg.isFinite() || !targetDeg.isFinite() || !toleranceDeg.isFinite() || toleranceDeg < 0.0) {
            return false
        }
        return abs(shortestAngleDelta(headingDeg, targetDeg)) <= toleranceDeg
    }

    /**
     * Great-circle distance between [a] and [b] in kilometers using the haversine formula.
     */
    fun haversineDistanceKm(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val sinHalfLat = sin(dLat / 2.0)
        val sinHalfLon = sin(dLon / 2.0)
        val h = (sinHalfLat * sinHalfLat + cos(lat1) * cos(lat2) * sinHalfLon * sinHalfLon)
            .coerceIn(0.0, 1.0)
        return 2.0 * EARTH_RADIUS_KM * asin(sqrt(h))
    }
}
