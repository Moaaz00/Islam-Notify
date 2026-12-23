package com.islamnotify.qibla.domain.math

import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.ShadowGuidance
import com.islamnotify.qibla.domain.model.SolarPosition
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure Kotlin NOAA / Jean Meeus solar position calculator with no Android or `java.time`
 * dependencies (safe on minSdk 24 without desugaring).
 */
object SolarCalculator {
    private const val MILLIS_PER_DAY = 86_400_000.0
    private const val MILLIS_PER_DAY_LONG = 86_400_000L
    private const val MILLIS_PER_MINUTE = 60_000.0
    private const val UNIX_EPOCH_JULIAN_DAY = 2_440_587.5
    private const val J2000_JULIAN_DAY = 2_451_545.0
    private const val DAYS_PER_JULIAN_CENTURY = 36_525.0

    /** Above this elevation shadows are too short to align reliably. */
    const val MAX_USABLE_ELEVATION_DEGREES: Double = 80.0

    /**
     * Computes solar azimuth (`[0.0, 360.0)` clockwise from True North) and apparent elevation
     * (`[-90.0, 90.0]` including standard atmospheric refraction) for [point] at [utcMillis].
     */
    fun computeSolarPosition(point: GeoPoint, utcMillis: Long): SolarPosition {
        require(point.isValid()) { "Invalid coordinates: $point" }

        val jd = utcMillis / MILLIS_PER_DAY + UNIX_EPOCH_JULIAN_DAY
        val t = (jd - J2000_JULIAN_DAY) / DAYS_PER_JULIAN_CENTURY

        // Geometric mean longitude and mean anomaly of the Sun (degrees).
        val meanLongDeg = AngleMath.normalizeDegrees(280.46646 + t * (36000.76983 + 0.0003032 * t))
        val meanAnomalyDeg = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val meanAnomalyRad = Math.toRadians(meanAnomalyDeg)

        // Eccentricity of Earth's orbit.
        val eccentricity = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)

        // Equation of center and apparent solar longitude (degrees).
        val eqOfCenterDeg = sin(meanAnomalyRad) * (1.914602 - t * (0.004817 + 0.000014 * t)) +
            sin(2.0 * meanAnomalyRad) * (0.019993 - 0.000101 * t) +
            sin(3.0 * meanAnomalyRad) * 0.000289
        val sunTrueLongDeg = meanLongDeg + eqOfCenterDeg
        val omegaDeg = 125.04 - 1934.136 * t
        val sunAppLongDeg = sunTrueLongDeg - 0.00569 - 0.00478 * sin(Math.toRadians(omegaDeg))

        // Corrected obliquity of the ecliptic (degrees).
        val meanObliqDeg = 23.0 + (26.0 + (21.448 - t * (46.8150 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val obliqCorrDeg = meanObliqDeg + 0.00256 * cos(Math.toRadians(omegaDeg))
        val obliqCorrRad = Math.toRadians(obliqCorrDeg)

        // Solar declination (radians).
        val declRad = asin((sin(obliqCorrRad) * sin(Math.toRadians(sunAppLongDeg))).coerceIn(-1.0, 1.0))

        // Equation of time (minutes).
        val y = tan(obliqCorrRad / 2.0).let { it * it }
        val meanLongRad = Math.toRadians(meanLongDeg)
        val eqOfTimeMin = 4.0 * Math.toDegrees(
            y * sin(2.0 * meanLongRad) -
                2.0 * eccentricity * sin(meanAnomalyRad) +
                4.0 * eccentricity * y * sin(meanAnomalyRad) * cos(2.0 * meanLongRad) -
                0.5 * y * y * sin(4.0 * meanLongRad) -
                1.25 * eccentricity * eccentricity * sin(2.0 * meanAnomalyRad),
        )

        // True solar time (minutes in [0, 1440)) and hour angle (degrees in [-180, 180)).
        val millisInUtcDay = ((utcMillis % MILLIS_PER_DAY_LONG) + MILLIS_PER_DAY_LONG) % MILLIS_PER_DAY_LONG
        val utcMinutes = millisInUtcDay / MILLIS_PER_MINUTE
        val trueSolarTimeMin = ((utcMinutes + eqOfTimeMin + 4.0 * point.longitude) % 1440.0 + 1440.0) % 1440.0
        val hourAngleDeg = trueSolarTimeMin / 4.0 - 180.0
        val hourAngleRad = Math.toRadians(hourAngleDeg)

        val latRad = Math.toRadians(point.latitude)
        val cosZenith = (sin(latRad) * sin(declRad) + cos(latRad) * cos(declRad) * cos(hourAngleRad))
            .coerceIn(-1.0, 1.0)
        val geomElevationDeg = 90.0 - Math.toDegrees(acos(cosZenith))
        val apparentElevationDeg = (geomElevationDeg + atmosphericRefractionDeg(geomElevationDeg))
            .coerceIn(-90.0, 90.0)

        // Equivalent to NOAA's azimuth formula, avoiding acos precision loss near solar noon.
        // East = -cos(decl)*sin(ha), North = sin(decl)*cos(lat) - cos(decl)*sin(lat)*cos(ha).
        // Dividing both by cos(decl) (> 0 everywhere since |decl| <= 23.44°) preserves the angle.
        val eastComponent = -sin(hourAngleRad)
        val northComponent = tan(declRad) * cos(latRad) - sin(latRad) * cos(hourAngleRad)
        val azimuthDeg = AngleMath.normalizeDegrees(Math.toDegrees(atan2(eastComponent, northComponent)))

        return SolarPosition(
            azimuthDegrees = azimuthDeg,
            elevationDegrees = apparentElevationDeg,
        )
    }

    /**
     * Computes shadow-based guidance for [point] at [utcMillis].
     *
     * The shadow azimuth is strictly opposite the sun (`normalizeDegrees(sunAzimuth + 180.0)`).
     */
    fun computeShadowGuidance(point: GeoPoint, utcMillis: Long): ShadowGuidance {
        val position = computeSolarPosition(point, utcMillis)
        return when {
            position.elevationDegrees <= 0.0 -> ShadowGuidance.SunBelowHorizon
            position.elevationDegrees > MAX_USABLE_ELEVATION_DEGREES ->
                ShadowGuidance.SunTooHighOverhead(elevationDegrees = position.elevationDegrees)
            else -> ShadowGuidance.Usable(
                shadowAzimuthDegrees = AngleMath.normalizeDegrees(position.azimuthDegrees + 180.0),
                sunElevationDegrees = position.elevationDegrees,
                sunAzimuthDegrees = position.azimuthDegrees,
            )
        }
    }

    /** NOAA standard approximate atmospheric refraction correction in degrees. */
    private fun atmosphericRefractionDeg(elevationDeg: Double): Double = when {
        elevationDeg > 85.0 -> 0.0
        elevationDeg > 5.0 -> {
            val te = tan(Math.toRadians(elevationDeg))
            (58.1 / te - 0.07 / (te * te * te) + 0.000086 / (te * te * te * te * te)) / 3600.0
        }
        elevationDeg > -0.575 -> {
            (
                1735.0 + elevationDeg * (
                    -518.2 + elevationDeg * (
                        103.4 + elevationDeg * (-12.79 + elevationDeg * 0.711)
                        )
                    )
                ) / 3600.0
        }
        else -> {
            val te = tan(Math.toRadians(elevationDeg))
            if (te == 0.0) 0.0 else (-20.774 / te) / 3600.0
        }
    }
}
