package com.islamnotify.qibla.domain.math

import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.QiblaBearingResult
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Spherical initial bearing to the same Kaaba coordinates used for distance with guards for invalid coordinates,
 * the Kaaba itself, near-Kaaba distances, the Kaaba's antipode, and non-finite outputs.
 */
object QiblaCalculator {
    val KAABA: GeoPoint = GeoPoint(latitude = 21.422487, longitude = 39.826206)
    val KAABA_ANTIPODE: GeoPoint = GeoPoint(latitude = -21.422487, longitude = -140.173794)

    /** Distance below which the user is considered effectively standing at the Kaaba (1 meter). */
    const val AT_KAABA_DISTANCE_KM: Double = 0.001

    /** Distance below which bearing sensitivity warrants a near-Kaaba flag (1 km). */
    const val NEAR_KAABA_DISTANCE_KM: Double = 1.0

    /** Numerical tolerance for the non-unique bearing at the exact antipode. */
    private const val ANTIPODAL_DISTANCE_KM: Double = 0.001

    /**
     * Computes the Qibla bearing from [point].
     *
     * @return [QiblaBearingResult], or `null` if [point] has invalid/non-finite coordinates.
     */
    fun calculate(point: GeoPoint): QiblaBearingResult? {
        if (!point.isValid() || point.latitude == -90.0 || point.latitude == 90.0) return null

        val distanceKm = AngleMath.haversineDistanceKm(point, KAABA)
        if (distanceKm < AT_KAABA_DISTANCE_KM) {
            return QiblaBearingResult.AtKaaba
        }

        val antipodeDistanceKm = AngleMath.haversineDistanceKm(point, KAABA_ANTIPODE)
        if (antipodeDistanceKm.isFinite() && antipodeDistanceKm <= ANTIPODAL_DISTANCE_KM) {
            return QiblaBearingResult.Antipodal
        }

        val latitude = Math.toRadians(point.latitude)
        val kaabaLatitude = Math.toRadians(KAABA.latitude)
        val deltaLongitude = Math.toRadians(AngleMath.normalizeSignedDegrees(KAABA.longitude - point.longitude))
        val east = sin(deltaLongitude) * cos(kaabaLatitude)
        val north = cos(latitude) * sin(kaabaLatitude) -
            sin(latitude) * cos(kaabaLatitude) * cos(deltaLongitude)
        val rawDirection = Math.toDegrees(atan2(east, north))

        return QiblaBearingResult.Bearing(
            degreesFromTrueNorth = AngleMath.normalizeDegrees(rawDirection),
            distanceKm = distanceKm,
            isNearKaaba = distanceKm < NEAR_KAABA_DISTANCE_KM,
        )
    }
}
