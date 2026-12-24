package com.islamnotify.qibla.domain.sensor

import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.MagneticHealth

/**
 * Source currently supplying device heading readings.
 */
enum class HeadingProviderType {
    FUSED_ORIENTATION_PROVIDER,
    ROTATION_VECTOR,
    GEOMAGNETIC_ROTATION_VECTOR,
    ACCEL_MAG_RAW,
    NONE,
}

enum class HeadingAccuracy { UNKNOWN, NORMAL, LOW, UNRELIABLE }

/**
 * Hardware/virtual sensor availability relevant to Qibla heading and interference detection.
 */
data class DeviceSensorCapabilities(
    val hasMagnetometer: Boolean,
    val hasUncalibratedMagnetometer: Boolean,
    val hasRealGyroscope: Boolean,
    val hasRotationVector: Boolean,
    val hasGeomagneticRotationVector: Boolean,
    val hasAccelerometer: Boolean,
)

/**
 * Expected geomagnetic field parameters at a geographic location and time
 * (sourced from the World Magnetic Model via Android's `GeomagneticField`).
 *
 * @property expectedMicroTesla Total field intensity `|B|` in microtesla (µT).
 * @property expectedInclinationDeg Dip angle in degrees (`+` downward in Northern Hemisphere,
 *   `-` upward in Southern Hemisphere).
 * @property declinationDeg Angle from True North to Magnetic North in degrees (positive east).
 */
data class MagneticExpectation(
    val expectedMicroTesla: Double,
    val expectedInclinationDeg: Double,
    val declinationDeg: Double,
    val horizontalMicroTesla: Double? = null,
    val location: GeoPoint? = null,
)

/**
 * Single magnetometer measurement in microtesla (µT).
 *
 * When [isUncalibrated] is `true`, [rawX]/[rawY]/[rawZ] include the hard-iron bias offset
 * estimated by the sensor HAL in [biasX]/[biasY]/[biasZ].
 */
data class MagneticSample(
    val rawX: Float,
    val rawY: Float,
    val rawZ: Float,
    val biasX: Float = 0f,
    val biasY: Float = 0f,
    val biasZ: Float = 0f,
    val isUncalibrated: Boolean,
    val timestampNanos: Long,
)

/**
 * Diagnostic summary produced by [MagneticInterferenceEvaluator].
 */
data class MagneticHealthReport(
    val health: MagneticHealth,
    val measuredMicroTesla: Double?,
    val expectedMicroTesla: Double?,
    val inclinationErrorDeg: Double?,
    val fieldVarianceMicroTesla: Double?,
    val gyroMagMismatchDeg: Double?,
    val reasons: List<String>,
    val geomagneticLocation: GeoPoint? = null,
)

/**
 * Normalized device heading reading emitted by the sensor engine.
 *
 * @property trueNorthHeadingDeg Clockwise heading from True North normalized to `[0.0, 360.0)`
 *   (or Magnetic North when [isTrueNorthCorrected] is `false`).
 * @property conservativeErrorDeg Optional conservative heading error estimate in degrees
 *   from the device's heading provider.
 * @property provider Heading sensor source that generated this reading.
 * @property isTrueNorthCorrected `true` when the local magnetic declination was applied.
 * @property pitchDeg Device pitch angle in degrees.
 * @property rollDeg Device roll angle in degrees.
 * @property isTooTilted `true` when pitch or roll exceeds [TiltGuard]'s threshold.
 * @property timestampNanos Reading timestamp in elapsed-realtime nanoseconds.
 */
data class HeadingReading(
    val trueNorthHeadingDeg: Double,
    val conservativeErrorDeg: Double?,
    val provider: HeadingProviderType,
    val isTrueNorthCorrected: Boolean,
    val pitchDeg: Double,
    val rollDeg: Double,
    val isTooTilted: Boolean,
    val timestampNanos: Long,
    val accuracy: HeadingAccuracy = HeadingAccuracy.UNKNOWN,
    val geomagneticLocation: GeoPoint? = null,
    val displayRotation: Int? = null,
)
