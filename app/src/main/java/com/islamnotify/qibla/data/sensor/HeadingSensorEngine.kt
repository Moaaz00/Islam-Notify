package com.islamnotify.qibla.data.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingAccuracy
import com.islamnotify.qibla.domain.sensor.HeadingProviderType
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticExpectation
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import com.islamnotify.qibla.domain.sensor.MagneticInterferenceEvaluator
import com.islamnotify.qibla.domain.sensor.MagneticSample
import com.islamnotify.qibla.domain.sensor.MagneticTurnComparison
import com.islamnotify.qibla.domain.sensor.TiltGuard
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/**
 * Headless Android sensor engine providing:
 * - Magnetic-north heading from Android rotation vectors, with a gravity/magnetometer fallback.
 * - Per-session magnetic interference smoke-alarm reports via [MagneticInterferenceEvaluator].
 * - Magnetometer-free `TYPE_GAME_ROTATION_VECTOR` azimuth for optional pure-gyro turn guidance.
 */
class HeadingSensorEngine(
    context: Context,
    private val geomagneticModelProvider: GeomagneticModelProvider = GeomagneticModelProvider(),
) {
    private val appContext: Context = context.applicationContext
    private val sensorManager: SensorManager? =
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val capabilityDetector = SensorCapabilityDetector(sensorManager)

    @Volatile
    private var currentExpectation: MagneticExpectation? = null

    @Volatile
    private var displayRotation: Int = Surface.ROTATION_0

    private data class TimedAzimuth(val degrees: Double, val timestampNanos: Long)
    private var latestVectorAzimuth: TimedAzimuth? = null

    /** Returns detected hardware and virtual sensor capabilities. */
    fun capabilities(): DeviceSensorCapabilities = capabilityDetector.detect()

    /** Updates the local World Magnetic Model expectation, or clears it without a valid point. */
    fun updateLocation(point: GeoPoint?, altitudeMeters: Float = 0f) {
        currentExpectation = point?.takeIf { it.isValid() }
            ?.let { geomagneticModelProvider.expectationFor(it, altitudeMeters) }
    }

    /** Updates the current display rotation (`Surface.ROTATION_*`) for portrait-safe remapping. */
    fun updateDisplayRotation(surfaceRotation: Int) {
        displayRotation = surfaceRotation
    }

    /**
     * Uses sources with a defined magnetic reference so declination is applied exactly once.
     * A provider that fails registration or stops producing valid samples yields to the next source.
     */
    fun headingReadings(): Flow<HeadingReading> = callbackFlow {
        val manager = sensorManager
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val providers = buildList {
            manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
                add(HeadingProviderType.ROTATION_VECTOR to listOf(it))
            }
            manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)?.let {
                add(HeadingProviderType.GEOMAGNETIC_ROTATION_VECTOR to listOf(it))
            }
            val gravity = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val magnetometer = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
                ?: manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED)
            if (gravity != null && magnetometer != null) {
                add(HeadingProviderType.ACCEL_MAG_RAW to listOf(gravity, magnetometer))
            }
        }

        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        var activeListener: SensorEventListener? = null
        var lastEmittedNanos = 0L
        var nextProvider = 0
        var lastReadingNanos = SystemClock.elapsedRealtimeNanos()
        var lastIsTooTilted = false

        fun startNextProvider() {
            activeListener?.let(manager::unregisterListener)
            activeListener = null
            while (nextProvider < providers.size) {
                val (provider, sensors) = providers[nextProvider++]
                val gravity = FloatArray(3)
                val mag = FloatArray(3)
                var gravityNanos: Long? = null
                var magNanos: Long? = null
                var magQuality = HeadingAccuracy.UNKNOWN
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        if (activeListener !== this) return
                        val age = SystemClock.elapsedRealtimeNanos() - event.timestamp
                        if (age !in 0..HEADING_PROVIDER_TIMEOUT_NANOS) return
                        val isRaw = provider == HeadingProviderType.ACCEL_MAG_RAW
                        val quality: HeadingAccuracy
                        val error: Double?
                        if (isRaw) {
                            when (event.sensor.type) {
                                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                                    gravityNanos = event.timestamp.takeIf {
                                        copyGravity(event.values, gravity)
                                    }
                                }
                                else -> {
                                    magNanos = event.timestamp.takeIf {
                                        copyMagneticField(event, mag)
                                    }
                                    magQuality = magneticAccuracy(event.accuracy, event.sensor.type)
                                }
                            }
                            val gTime = gravityNanos ?: return
                            val mTime = magNanos ?: return
                            if (kotlin.math.abs(gTime - mTime) > SENSOR_PAIR_MAX_SKEW_NANOS ||
                                !SensorManager.getRotationMatrix(rotationMatrix, null, gravity, mag)
                            ) return
                            quality = magQuality
                            error = null
                        } else {
                            if (!setRotationMatrix(rotationMatrix, event.values)) return
                            quality = magneticAccuracy(event.accuracy, event.sensor.type)
                            error = event.values.getOrNull(4)
                                ?.takeIf { it.isFinite() && it >= 0f }
                                ?.let { Math.toDegrees(it.toDouble()).coerceAtMost(180.0) }
                        }
                        val rotation = displayRotation
                        val orientation = extractOrientationDegrees(
                            rotationMatrix, remappedMatrix, orientationAngles, rotation,
                        ) ?: return
                        val expectation = currentExpectation
                        lastIsTooTilted = TiltGuard.isTooTiltedFromScreenNormal(
                            upComponent = orientation.screenNormalUp,
                            wasTilted = lastIsTooTilted,
                        )
                        if (event.timestamp <= lastEmittedNanos) return
                        lastReadingNanos = SystemClock.elapsedRealtimeNanos()
                        lastEmittedNanos = event.timestamp
                        latestVectorAzimuth = if (!isRaw && !lastIsTooTilted) {
                            TimedAzimuth(
                                Math.toDegrees(kotlin.math.atan2(rotationMatrix[1].toDouble(), rotationMatrix[4].toDouble())),
                                event.timestamp,
                            )
                        } else {
                            null
                        }
                        val declination = expectation?.declinationDeg
                        trySend(
                            HeadingReading(
                                trueNorthHeadingDeg = AngleMath.normalizeDegrees(
                                    orientation.azimuthDeg + (declination ?: 0.0),
                                ),
                                conservativeErrorDeg = error,
                                provider = provider,
                                isTrueNorthCorrected = declination != null,
                                pitchDeg = orientation.pitchDeg,
                                rollDeg = orientation.rollDeg,
                                isTooTilted = lastIsTooTilted,
                                timestampNanos = event.timestamp,
                                accuracy = quality,
                                geomagneticLocation = expectation?.location,
                                displayRotation = rotation,
                            ),
                        )
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                activeListener = listener
                if (sensors.all { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }) {
                    lastReadingNanos = SystemClock.elapsedRealtimeNanos()
                    return
                }
                manager.unregisterListener(listener)
                activeListener = null
            }
            close()
        }

        try {
            startNextProvider()
            val watchdog = launch {
                while (activeListener != null && nextProvider < providers.size) {
                    delay(250)
                    if (SystemClock.elapsedRealtimeNanos() - lastReadingNanos >= HEADING_PROVIDER_TIMEOUT_NANOS) {
                        startNextProvider()
                    }
                }
            }
            awaitClose { watchdog.cancel() }
        } finally {
            activeListener?.let(manager::unregisterListener)
            activeListener = null
            latestVectorAzimuth = null
        }
    }.flowOn(Dispatchers.Main.immediate)

    /**
     * Cold flow of per-session [MagneticHealthReport] smoke-alarm updates.
     *
     * Uses `TYPE_MAGNETIC_FIELD_UNCALIBRATED` when available (falling back to
     * `TYPE_MAGNETIC_FIELD`), pairs it with `TYPE_GRAVITY` / `TYPE_ACCELEROMETER` for dip
     * verification, and cross-checks against `TYPE_GAME_ROTATION_VECTOR` when a real gyro exists.
     */
    fun magneticHealthReports(): Flow<MagneticHealthReport> = callbackFlow {
        val manager = sensorManager
        val caps = capabilityDetector.detect()
        val uncalibratedMag = manager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED)
        val calibratedMag = manager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val magSensor = uncalibratedMag ?: calibratedMag

        if (manager == null || magSensor == null) {
            trySend(
                MagneticHealthReport(
                    health = MagneticHealth.UNAVAILABLE,
                    measuredMicroTesla = null,
                    expectedMicroTesla = currentExpectation?.expectedMicroTesla,
                    inclinationErrorDeg = null,
                    fieldVarianceMicroTesla = null,
                    gyroMagMismatchDeg = null,
                    reasons = listOf("No magnetometer available"),
                ),
            )
            close()
            return@callbackFlow
        }

        val evaluator = MagneticInterferenceEvaluator()
        val isClosed = AtomicBoolean(false)

        val gravitySensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gameRotSensor = if (caps.hasRealGyroscope) {
            manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        } else {
            null
        }

        val gravity = FloatArray(3)
        var gravityNanos: Long? = null
        val correctedMagVec = FloatArray(3)
        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val inclinationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)

        var latestGameOrientation: OrientationAnglesDeg? = null
        var gameNanos = 0L
        var previousExpectation: MagneticExpectation? = null
        val turnComparison = MagneticTurnComparison(evaluator)
        var activeMagType = magSensor.type
        var lastValidMagneticNanos = SystemClock.elapsedRealtimeNanos()

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (isClosed.get() ||
                    SystemClock.elapsedRealtimeNanos() - event.timestamp !in 0..HEADING_PROVIDER_TIMEOUT_NANOS
                ) return
                when (event.sensor.type) {
                    Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                        gravityNanos = event.timestamp.takeIf { copyGravity(event.values, gravity) }
                    }

                    Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                        latestGameOrientation = if (setRotationMatrix(rotationMatrix, event.values)) {
                            extractOrientationDegrees(
                                rotationMatrix, remappedMatrix, orientationAngles, Surface.ROTATION_0,
                            )
                        } else {
                            null
                        }
                        gameNanos = event.timestamp
                    }

                    Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, Sensor.TYPE_MAGNETIC_FIELD -> {
                        if (event.sensor.type != activeMagType) return
                        val useUncalibrated = activeMagType == Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED
                        if (event.values.size < (if (useUncalibrated) 6 else 3)) return
                        val validField = copyMagneticField(event, correctedMagVec)
                        if (validField) lastValidMagneticNanos = SystemClock.elapsedRealtimeNanos()
                        val expectation = currentExpectation
                        if (previousExpectation != expectation) {
                            evaluator.reset()
                            turnComparison.reset()
                            previousExpectation = expectation
                        }
                        val sample = MagneticSample(
                            rawX = event.values[0],
                            rawY = event.values[1],
                            rawZ = event.values[2],
                            biasX = if (useUncalibrated) event.values[3] else 0f,
                            biasY = if (useUncalibrated) event.values[4] else 0f,
                            biasZ = if (useUncalibrated) event.values[5] else 0f,
                            isUncalibrated = useUncalibrated,
                            timestampNanos = event.timestamp,
                        )
                        val gravityForSample = gravityNanos
                            ?.takeIf { kotlin.math.abs(event.timestamp - it) <= SENSOR_PAIR_MAX_SKEW_NANOS }
                            ?.let { gravity }
                        val gyro = latestGameOrientation?.takeIf {
                            kotlin.math.abs(event.timestamp - gameNanos) <= GYRO_PAIR_MAX_SKEW_NANOS &&
                                !TiltGuard.isTooTiltedFromScreenNormal(it.screenNormalUp, wasTilted = false)
                        }
                        val vector = latestVectorAzimuth?.takeIf {
                            kotlin.math.abs(event.timestamp - it.timestampNanos) <= VECTOR_PAIR_MAX_SKEW_NANOS
                        }
                        val magOrientation = if (validField && gravityForSample != null &&
                            (gyro != null || vector != null)
                        ) {
                            computeMagOrientationDegrees(
                                gravityForSample, correctedMagVec, rotationMatrix, remappedMatrix,
                                inclinationMatrix, orientationAngles, Surface.ROTATION_0,
                            )?.takeUnless {
                                TiltGuard.isTooTiltedFromScreenNormal(it.screenNormalUp, wasTilted = false)
                            }
                        } else {
                            null
                        }
                        if (gyro != null && magOrientation != null) {
                            turnComparison.add(gyro.azimuthDeg, magOrientation.azimuthDeg, event.timestamp)
                        } else {
                            turnComparison.reset()
                        }

                        val diagnostic = evaluator.evaluate(
                            sample, expectation, gravityForSample,
                            vectorHeadingDeltaDeg = if (vector != null && magOrientation != null) {
                                AngleMath.shortestAngleDelta(vector.degrees, magOrientation.azimuthDeg)
                            } else {
                                null
                            },
                        )
                        val accuracy = magneticAccuracy(event.accuracy, event.sensor.type)
                        val report = if (diagnostic.health == MagneticHealth.CLEAN &&
                            (diagnostic.inclinationErrorDeg == null ||
                                accuracy == HeadingAccuracy.LOW || accuracy == HeadingAccuracy.UNRELIABLE)
                        ) {
                            diagnostic.copy(
                                health = MagneticHealth.CAUTION,
                                reasons = listOf("Magnetic field could not be fully verified"),
                            )
                        } else {
                            diagnostic
                        }
                        trySend(report)
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun switchToCalibrated(): Boolean {
            if (calibratedMag == null || activeMagType == calibratedMag.type) return false
            if (!manager.registerListener(listener, calibratedMag, SensorManager.SENSOR_DELAY_GAME)) return false
            manager.unregisterListener(listener, magSensor)
            activeMagType = calibratedMag.type
            evaluator.reset()
            turnComparison.reset()
            return true
        }

        if (!manager.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_GAME) &&
            !switchToCalibrated()
        ) {
            close()
            return@callbackFlow
        }
        gravitySensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        gameRotSensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }

        val watchdog = launch {
            while (calibratedMag != null && activeMagType != calibratedMag.type) {
                delay(250)
                if (SystemClock.elapsedRealtimeNanos() - lastValidMagneticNanos >= HEADING_PROVIDER_TIMEOUT_NANOS) {
                    switchToCalibrated()
                    break
                }
            }
        }
        awaitClose {
            isClosed.set(true)
            watchdog.cancel()
            manager.unregisterListener(listener)
        }
    }.flowOn(Dispatchers.Main.immediate)

    /**
     * Cold flow of magnetometer-free azimuth in `[0.0, 360.0)` from `TYPE_GAME_ROTATION_VECTOR`.
     *
     * Closes immediately without emitting when the device lacks a real gyroscope.
     */
    fun gameRotationAzimuthDegrees(): Flow<Double> = callbackFlow {
        val manager = sensorManager
        val caps = capabilityDetector.detect()
        val gameRotSensor = if (caps.hasRealGyroscope) {
            manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        } else {
            null
        }
        if (manager == null || gameRotSensor == null) {
            close()
            return@callbackFlow
        }

        val isClosed = AtomicBoolean(false)
        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (isClosed.get()) return
                val extracted = try {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    extractOrientationDegrees(
                        rotationMatrix = rotationMatrix,
                        remappedMatrix = remappedMatrix,
                        outAngles = orientationAngles,
                        surfaceRotation = displayRotation,
                    )
                } catch (_: Throwable) {
                    null
                } ?: return
                val normalized = AngleMath.normalizeDegrees(extracted.azimuthDeg)
                if (normalized.isFinite()) {
                    trySend(normalized)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        manager.registerListener(listener, gameRotSensor, SensorManager.SENSOR_DELAY_UI)

        awaitClose {
            isClosed.set(true)
            manager.unregisterListener(listener)
        }
    }

    private data class OrientationAnglesDeg(
        val azimuthDeg: Double,
        val pitchDeg: Double,
        val rollDeg: Double,
        val screenNormalUp: Double,
    )

    private fun extractOrientationDegrees(
        rotationMatrix: FloatArray,
        remappedMatrix: FloatArray,
        outAngles: FloatArray,
        surfaceRotation: Int,
    ): OrientationAnglesDeg? {
        val targetMatrix = remapForDisplay(rotationMatrix, remappedMatrix, surfaceRotation)
        SensorManager.getOrientation(targetMatrix, outAngles)
        val azimuthDeg = Math.toDegrees(outAngles[0].toDouble())
        val pitchDeg = Math.toDegrees(outAngles[1].toDouble())
        val rollDeg = Math.toDegrees(outAngles[2].toDouble())
        if (!azimuthDeg.isFinite() || !pitchDeg.isFinite() || !rollDeg.isFinite()) {
            return null
        }
        return OrientationAnglesDeg(
            azimuthDeg = azimuthDeg,
            pitchDeg = pitchDeg,
            rollDeg = rollDeg,
            screenNormalUp = targetMatrix[8].toDouble(),
        )
    }

    private fun computeMagOrientationDegrees(
        gravity: FloatArray,
        mag: FloatArray,
        rotationMatrix: FloatArray,
        remappedMatrix: FloatArray,
        inclinationMatrix: FloatArray,
        outAngles: FloatArray,
        surfaceRotation: Int,
    ): OrientationAnglesDeg? {
        val ok = try {
            SensorManager.getRotationMatrix(rotationMatrix, inclinationMatrix, gravity, mag)
        } catch (_: Throwable) {
            false
        }
        if (!ok) return null
        return extractOrientationDegrees(
            rotationMatrix = rotationMatrix,
            remappedMatrix = remappedMatrix,
            outAngles = outAngles,
            surfaceRotation = surfaceRotation,
        )
    }

    private fun remapForDisplay(
        rotationMatrix: FloatArray,
        remappedMatrix: FloatArray,
        surfaceRotation: Int,
    ): FloatArray {
        val (axisX, axisY) = when (surfaceRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> return rotationMatrix
        }
        val remapped = SensorManager.remapCoordinateSystem(
            rotationMatrix,
            axisX,
            axisY,
            remappedMatrix,
        )
        return if (remapped) remappedMatrix else rotationMatrix
    }

    private fun setRotationMatrix(matrix: FloatArray, values: FloatArray): Boolean {
        if (values.size < 4) return false
        var normSquared = 0f
        for (index in 0..3) normSquared += values[index] * values[index]
        if (normSquared !in 0.95f..1.05f) return false
        SensorManager.getRotationMatrixFromVector(matrix, values)
        return true
    }

    private fun copyGravity(values: FloatArray, target: FloatArray): Boolean {
        if (values.size < 3) return false
        val normSquared = values[0] * values[0] + values[1] * values[1] + values[2] * values[2]
        if (normSquared !in 64f..144f) return false
        values.copyInto(target, endIndex = 3)
        return true
    }

    private fun copyMagneticField(event: SensorEvent, target: FloatArray): Boolean {
        val uncalibrated = event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED
        if (event.values.size < (if (uncalibrated) 6 else 3)) return false
        for (index in 0..2) {
            val value = event.values[index] - if (uncalibrated) event.values[index + 3] else 0f
            if (!value.isFinite()) return false
            target[index] = value
        }
        return true
    }

    private fun magneticAccuracy(accuracy: Int, sensorType: Int): HeadingAccuracy {
        if (sensorType == Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED) return HeadingAccuracy.UNKNOWN
        return when (accuracy) {
            SensorManager.SENSOR_STATUS_UNRELIABLE -> HeadingAccuracy.UNRELIABLE
            SensorManager.SENSOR_STATUS_ACCURACY_LOW -> HeadingAccuracy.LOW
            SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM,
            SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> HeadingAccuracy.NORMAL
            else -> HeadingAccuracy.UNKNOWN
        }
    }

    private companion object {
        const val VECTOR_PAIR_MAX_SKEW_NANOS = 30_000_000L
        const val GYRO_PAIR_MAX_SKEW_NANOS = 40_000_000L
        const val HEADING_PROVIDER_TIMEOUT_NANOS = 1_000_000_000L
        const val SENSOR_PAIR_MAX_SKEW_NANOS = 100_000_000L
    }
}
