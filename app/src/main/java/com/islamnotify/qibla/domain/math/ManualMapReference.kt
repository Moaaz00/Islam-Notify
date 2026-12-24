package com.islamnotify.qibla.domain.math

import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Rejection reason when a tapped landmark point [L] cannot be safely used to establish a heading.
 */
enum class LandmarkRejectionReason {
    INVALID_COORDINATE,
    POLE,
    COINCIDENT,
    ANTIPODAL,
    DEGENERATE,
    WITHIN_GPS_UNCERTAINTY,
}

/**
 * Result of evaluating a user-tapped landmark point [L] relative to confirmed origin [O].
 */
sealed interface LandmarkTapEvaluation {
    data class Accepted(
        val bearingDeg: Double,
        val distanceMeters: Double,
        val isCloseCaution: Boolean,
    ) : LandmarkTapEvaluation

    data class Rejected(
        val reason: LandmarkRejectionReason,
        val distanceMeters: Double? = null,
    ) : LandmarkTapEvaluation
}

/**
 * Display-safe classification of the relative angle from the map's top edge (`H`) to Qibla (`Q`).
 */
enum class RelativeDirectionKind {
    STRAIGHT_AHEAD,
    RIGHT,
    LEFT,
    BEHIND,
}

/**
 * Resolved relative Qibla direction from the current manual map orientation `H`.
 */
sealed interface ManualRelativeDirection {
    data object Unavailable : ManualRelativeDirection
    data object AtKaaba : ManualRelativeDirection
    data object Antipodal : ManualRelativeDirection
    data class Direction(
        val signedDeltaDeg: Double,
        val roundedAbsDeg: Int,
        val kind: RelativeDirectionKind,
    ) : ManualRelativeDirection
}

/**
 * Pure Kotlin geometry for Manual Map point-and-align (Trial 2A).
 *
 * Uses the exact same spherical initial-bearing convention as [QiblaCalculator]:
 * - `O` is the confirmed position.
 * - `Q` is the true-north bearing from `QiblaCalculator.calculate(O)`.
 * - `H` is the geographic bearing represented by the top of the map.
 * - Relative result is `AngleMath.shortestAngleDelta(H, Q)` where `+` is clockwise (physical right)
 *   and `−` is counter-clockwise (physical left), identical in Arabic and English.
 *
 * Intentionally free of Android, screen coordinates, and MapLibre imports.
 */
object ManualMapReference {
    /** Mean Earth radius in meters (consistent with [AngleMath]). */
    private const val EARTH_RADIUS_METERS = 6_371_008.8

    /** Minimum separation below which two points are treated as indistinguishable (1 cm). */
    const val MIN_COINCIDENT_METERS: Double = 0.01

    /** Tolerance around exact antipodal separation (1 m). */
    const val ANTIPODAL_TOLERANCE_METERS: Double = 1.0

    /** Field-test heuristic: warn when a tapped landmark is closer than 10 m. */
    const val CLOSE_LANDMARK_MIN_METERS: Double = 10.0

    /** Field-test heuristic: warn when a tapped landmark is closer than 12x GPS accuracy radius. */
    const val CLOSE_LANDMARK_ACCURACY_MULTIPLIER: Double = 12.0

    /** Great-circle distance in meters between [a] and [b]. */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double =
        AngleMath.haversineDistanceKm(a, b) * 1_000.0

    /**
     * Computes the spherical initial true-north bearing from [origin] to [target] in `[0.0, 360.0)`,
     * returning `null` for invalid coordinates, poles, coincident/antipodal pairs, or degenerate vectors.
     */
    fun initialBearingDegrees(origin: GeoPoint, target: GeoPoint): Double? =
        computeInitialBearingOrReason(origin, target).first

    /**
     * Evaluates an optional landmark tap [target] relative to confirmed origin [origin].
     *
     * @param originGpsAccuracyMeters Pass the GPS horizontal uncertainty radius **only** when
     *   [origin] is that raw device fix. Pass `null` for corrected/pinned origins or unknown accuracy.
     */
    fun evaluateLandmarkTap(
        origin: GeoPoint,
        target: GeoPoint,
        originGpsAccuracyMeters: Float? = null,
    ): LandmarkTapEvaluation {
        val (bearing, rejection) = computeInitialBearingOrReason(origin, target)
        if (rejection != null || bearing == null) {
            val dist = if (origin.isValid() && target.isValid()) distanceMeters(origin, target) else null
            return LandmarkTapEvaluation.Rejected(
                reason = rejection ?: LandmarkRejectionReason.DEGENERATE,
                distanceMeters = dist,
            )
        }

        val distMeters = distanceMeters(origin, target)
        val validAccuracy = originGpsAccuracyMeters?.takeIf { it.isFinite() && it > 0f }?.toDouble()
        if (validAccuracy != null && distMeters <= validAccuracy) {
            return LandmarkTapEvaluation.Rejected(
                reason = LandmarkRejectionReason.WITHIN_GPS_UNCERTAINTY,
                distanceMeters = distMeters,
            )
        }

        val tooCloseAbsolute = distMeters < CLOSE_LANDMARK_MIN_METERS
        val tooCloseRelative = validAccuracy != null &&
            distMeters < CLOSE_LANDMARK_ACCURACY_MULTIPLIER * validAccuracy

        return LandmarkTapEvaluation.Accepted(
            bearingDeg = bearing,
            distanceMeters = distMeters,
            isCloseCaution = tooCloseAbsolute || tooCloseRelative,
        )
    }

    /**
     * Computes the signed relative angle from the map's top bearing [mapTopBearingDeg] (`H`) to
     * [qiblaBearing] (`Q`), preventing rounded `360°` or `-0°` labels.
     */
    fun resolveRelativeDirection(
        mapTopBearingDeg: Double,
        qiblaBearing: QiblaBearingResult?,
    ): ManualRelativeDirection {
        if (!mapTopBearingDeg.isFinite()) return ManualRelativeDirection.Unavailable
        return when (qiblaBearing) {
            null -> ManualRelativeDirection.Unavailable
            QiblaBearingResult.AtKaaba -> ManualRelativeDirection.AtKaaba
            QiblaBearingResult.Antipodal -> ManualRelativeDirection.Antipodal
            is QiblaBearingResult.Bearing -> {
                if (!qiblaBearing.degreesFromTrueNorth.isFinite()) {
                    return ManualRelativeDirection.Unavailable
                }
                val signed = AngleMath.shortestAngleDelta(
                    fromDeg = AngleMath.normalizeDegrees(mapTopBearingDeg),
                    toDeg = AngleMath.normalizeDegrees(qiblaBearing.degreesFromTrueNorth),
                )
                if (!signed.isFinite()) return ManualRelativeDirection.Unavailable
                val cleanSigned = if (signed == 0.0) 0.0 else signed
                val roundedAbs = abs(cleanSigned).roundToInt().coerceIn(0, 180)
                val kind = when {
                    roundedAbs == 0 -> RelativeDirectionKind.STRAIGHT_AHEAD
                    roundedAbs == 180 -> RelativeDirectionKind.BEHIND
                    cleanSigned > 0.0 -> RelativeDirectionKind.RIGHT
                    else -> RelativeDirectionKind.LEFT
                }
                ManualRelativeDirection.Direction(
                    signedDeltaDeg = cleanSigned,
                    roundedAbsDeg = roundedAbs,
                    kind = kind,
                )
            }
        }
    }

    /** Rotates [bearingDeg] by exactly `180°`, normalized to `[0.0, 360.0)`. */
    fun flip180(bearingDeg: Double): Double = AngleMath.normalizeDegrees(bearingDeg + 180.0)

    /** Returns the shortest signed delta required to turn the map from [currentBearingDeg] to [targetBearingDeg]. */
    fun shortestRotationDelta(currentBearingDeg: Double, targetBearingDeg: Double): Double =
        AngleMath.shortestAngleDelta(currentBearingDeg, targetBearingDeg)

    private fun computeInitialBearingOrReason(
        origin: GeoPoint,
        target: GeoPoint,
    ): Pair<Double?, LandmarkRejectionReason?> {
        if (!origin.isValid() || !target.isValid()) {
            return null to LandmarkRejectionReason.INVALID_COORDINATE
        }
        if (abs(origin.latitude) == 90.0 || abs(target.latitude) == 90.0) {
            return null to LandmarkRejectionReason.POLE
        }

        val distMeters = distanceMeters(origin, target)
        if (!distMeters.isFinite()) {
            return null to LandmarkRejectionReason.DEGENERATE
        }
        if (distMeters < MIN_COINCIDENT_METERS) {
            return null to LandmarkRejectionReason.COINCIDENT
        }
        val antipodeDist = distanceMeters(
            origin,
            GeoPoint(-target.latitude, AngleMath.normalizeSignedDegrees(target.longitude + 180.0)),
        )
        if (!antipodeDist.isFinite() || antipodeDist <= ANTIPODAL_TOLERANCE_METERS) {
            return null to LandmarkRejectionReason.ANTIPODAL
        }

        val p1 = Math.toRadians(origin.latitude)
        val p2 = Math.toRadians(target.latitude)
        val d = Math.toRadians(AngleMath.normalizeSignedDegrees(target.longitude - origin.longitude))
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(d)
        val y = sin(d) * cos(p2)
        if (!x.isFinite() || !y.isFinite() || hypot(x, y) < 1e-12) {
            return null to LandmarkRejectionReason.DEGENERATE
        }

        val bearing = AngleMath.normalizeDegrees(Math.toDegrees(atan2(y, x)))
        if (!bearing.isFinite()) {
            return null to LandmarkRejectionReason.DEGENERATE
        }
        return bearing to null
    }
}
