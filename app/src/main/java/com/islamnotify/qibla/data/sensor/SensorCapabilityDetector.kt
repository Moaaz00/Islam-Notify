package com.islamnotify.qibla.data.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities

/**
 * Inspects [SensorManager] to classify Qibla-relevant sensor capabilities.
 *
 * A gyroscope is only treated as real when both [Sensor.TYPE_GYROSCOPE] and
 * [Sensor.TYPE_GAME_ROTATION_VECTOR] are present, guarding against software/virtual
 * placeholders on budget devices.
 */
class SensorCapabilityDetector(
    private val sensorManager: SensorManager?,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager,
    )

    fun detect(): DeviceSensorCapabilities {
        val manager = sensorManager
            ?: return DeviceSensorCapabilities(
                hasMagnetometer = false,
                hasUncalibratedMagnetometer = false,
                hasRealGyroscope = false,
                hasRotationVector = false,
                hasGeomagneticRotationVector = false,
                hasAccelerometer = false,
            )

        val hasCalibratedMag = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null
        val hasUncalibratedMag =
            manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED) != null
        val hasRealGyroscope =
            manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null &&
                manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null

        return DeviceSensorCapabilities(
            hasMagnetometer = hasCalibratedMag || hasUncalibratedMag,
            hasUncalibratedMagnetometer = hasUncalibratedMag,
            hasRealGyroscope = hasRealGyroscope,
            hasRotationVector = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null,
            hasGeomagneticRotationVector =
                manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) != null,
            hasAccelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null,
        )
    }
}
