package com.islamnotify.qibla.data.sensor

import android.hardware.GeomagneticField
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.sensor.MagneticExpectation

/**
 * Wraps Android's World Magnetic Model ([GeomagneticField]) to compute expected field intensity,
 * inclination (dip), and magnetic declination for a given [GeoPoint].
 */
open class GeomagneticModelProvider {

    /**
     * Returns the expected geomagnetic parameters in microtesla (µT) and degrees, or `null`
     * when [point] is invalid or [altitudeMeters] is non-finite.
     */
    open fun expectationFor(
        point: GeoPoint,
        altitudeMeters: Float = 0f,
        timeMillis: Long = System.currentTimeMillis(),
    ): MagneticExpectation? {
        if (!point.isValid() || !altitudeMeters.isFinite()) return null
        val field = GeomagneticField(
            point.latitude.toFloat(),
            point.longitude.toFloat(),
            altitudeMeters,
            timeMillis,
        )
        // GeomagneticField.fieldStrength is in nanotesla (nT); divide by 1000 for microtesla (µT).
        val expectedMicroTesla = field.fieldStrength.toDouble() / 1000.0
        val horizontalMicroTesla = field.horizontalStrength.toDouble() / 1000.0
        val expectedInclinationDeg = field.inclination.toDouble()
        val declinationDeg = field.declination.toDouble()
        if (!expectedMicroTesla.isFinite() || expectedMicroTesla <= 0.0 ||
            !horizontalMicroTesla.isFinite() || horizontalMicroTesla < 0.0 ||
            !expectedInclinationDeg.isFinite() ||
            !declinationDeg.isFinite()
        ) {
            return null
        }
        return MagneticExpectation(
            expectedMicroTesla = expectedMicroTesla,
            expectedInclinationDeg = expectedInclinationDeg,
            declinationDeg = declinationDeg,
            horizontalMicroTesla = horizontalMicroTesla,
            location = point,
        )
    }
}
