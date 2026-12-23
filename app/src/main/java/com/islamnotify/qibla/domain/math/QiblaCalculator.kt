package com.islamnotify.qibla.domain.math

import com.batoulapps.adhan2.Coordinates
import com.batoulapps.adhan2.Qibla
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.QiblaBearingResult

/**
 * Pure Qibla bearing calculator wrapping `batoulapps.adhan2` with guards for invalid coordinates,
 * the Kaaba itself, near-Kaaba distances, the Kaaba's antipode, and non-finite outputs.
 */
object QiblaCalculator {
    val KAABA: GeoPoint = GeoPoint(latitude = 21.422487, longitude = 39.826206)
    val KAABA_ANTIPODE: GeoPoint = GeoPoint(latitude = -21.422487, longitude = -140.173794)

    /** Distance below which the user is considered effectively standing at the Kaaba (1 meter). */
    const val AT_KAABA_DISTANCE_KM: Double = 0.001

    /** Distance below which bearing sensitivity warrants a near-Kaaba flag (1 km). */
    const val NEAR_KAABA_DISTANCE_KM: Double = 1.0

    /** Radius around the Kaaba's antipode where any great-circle direction is valid (10 km). */
    const val ANTIPODAL_DISTANCE_KM: Double = 10.0

    /**
     * Computes the Qibla bearing from [point].
     *
     * @return [QiblaBearingResult], or `null` if [point] has invalid/non-finite coordinates.
     */
    fun calculate(point: GeoPoint): QiblaBearingResult? {
        if (!point.isValid()) return null

        val distanceKm = AngleMath.haversineDistanceKm(point, KAABA)
        if (!distanceKm.isFinite() || distanceKm < AT_KAABA_DISTANCE_KM) {
            return QiblaBearingResult.AtKaaba
        }

        val antipodeDistanceKm = AngleMath.haversineDistanceKm(point, KAABA_ANTIPODE)
        if (antipodeDistanceKm.isFinite() && antipodeDistanceKm <= ANTIPODAL_DISTANCE_KM) {
            return QiblaBearingResult.Antipodal
        }

        val rawDirection = Qibla(Coordinates(point.latitude, point.longitude)).direction
        if (!rawDirection.isFinite()) {
            return QiblaBearingResult.AtKaaba
        }

        return QiblaBearingResult.Bearing(
            degreesFromTrueNorth = AngleMath.normalizeDegrees(rawDirection),
            distanceKm = distanceKm,
            isNearKaaba = distanceKm < NEAR_KAABA_DISTANCE_KM,
        )
    }
}
