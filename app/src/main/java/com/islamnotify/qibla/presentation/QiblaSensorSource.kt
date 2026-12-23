package com.islamnotify.qibla.presentation

import com.islamnotify.qibla.data.sensor.HeadingSensorEngine
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import kotlinx.coroutines.flow.Flow

/**
 * Abstraction over [HeadingSensorEngine] so [QiblaViewModel] can be unit-tested cleanly
 * without Android framework dependencies.
 */
interface QiblaSensorSource {
    fun capabilities(): DeviceSensorCapabilities
    fun updateLocation(point: GeoPoint?)
    fun setFopLocationAvailable(available: Boolean) {}
    fun updateDisplayRotation(surfaceRotation: Int) {}
    fun headingReadings(): Flow<HeadingReading>
    fun magneticHealthReports(): Flow<MagneticHealthReport>
    fun gameRotationAzimuthDegrees(): Flow<Double>
}

/** Production adapter delegating to [HeadingSensorEngine]. */
class HeadingSensorEngineSource(
    private val engine: HeadingSensorEngine,
) : QiblaSensorSource {
    override fun capabilities(): DeviceSensorCapabilities = engine.capabilities()

    override fun updateLocation(point: GeoPoint?) {
        engine.updateLocation(point)
    }

    override fun setFopLocationAvailable(available: Boolean) {
        engine.setFopLocationAvailable(available)
    }

    override fun updateDisplayRotation(surfaceRotation: Int) {
        engine.updateDisplayRotation(surfaceRotation)
    }

    override fun headingReadings(): Flow<HeadingReading> = engine.headingReadings()

    override fun magneticHealthReports(): Flow<MagneticHealthReport> = engine.magneticHealthReports()

    override fun gameRotationAzimuthDegrees(): Flow<Double> = engine.gameRotationAzimuthDegrees()
}
