package com.islamnotify.qibla.data.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/**
 * Validates sensor event timestamps against `elapsedRealtimeNanos` while handling:
 * - Small negative DSP clock skew (`-maxFutureSkewNanos..maxAgeNanos`).
 * - Persistent OEM clock-domain mismatches (e.g., HAL stamping `CLOCK_MONOTONIC` instead of
 *   `CLOCK_BOOTTIME` after deep sleep): after [mismatchSamplesToLatch] consecutive live events
 *   with monotonically advancing timestamps outside the freshness window, latches onto
 *   receipt-time freshness (`nowNanos`) for that sensor stream.
 */
internal class SensorEventClockTracker(
    private val maxAgeNanos: Long = 1_000_000_000L,
    private val maxFutureSkewNanos: Long = 50_000_000L,
    private val mismatchSamplesToLatch: Int = 2,
) {
    private var lastOutOfRangeTimestampNanos: Long = 0L
    private var consecutiveMismatchSamples: Int = 0
    private var useReceiptTime: Boolean = false

    /**
     * Returns the freshness timestamp in `elapsedRealtimeNanos` if the event should be accepted,
     * or `null` if it should be dropped. Relative cross-sensor skew checks should continue using
     * raw `event.timestamp` differences.
     */
    fun freshnessNanos(eventTimestampNanos: Long, nowNanos: Long): Long? {
        if (eventTimestampNanos <= 0L) return null
        val age = nowNanos - eventTimestampNanos
        if (age in -maxFutureSkewNanos..maxAgeNanos) {
            consecutiveMismatchSamples = 0
            lastOutOfRangeTimestampNanos = 0L
            useReceiptTime = false
            return eventTimestampNanos
        }
        if (useReceiptTime) {
            return nowNanos
        }
        if (lastOutOfRangeTimestampNanos > 0L && eventTimestampNanos > lastOutOfRangeTimestampNanos) {
            consecutiveMismatchSamples++
            lastOutOfRangeTimestampNanos = eventTimestampNanos
            if (consecutiveMismatchSamples >= mismatchSamplesToLatch) {
                useReceiptTime = true
                return nowNanos
            }
            return null
        }
        lastOutOfRangeTimestampNanos = eventTimestampNanos
        consecutiveMismatchSamples = 1
        return null
    }

    fun reset() {
        lastOutOfRangeTimestampNanos = 0L
        consecutiveMismatchSamples = 0
        useReceiptTime = false
    }
}

/**
 * Headless Android sensor engine providing:
 * - Magnetic-north heading from Android rotation vectors, with a gravity/magnetometer fallback.
 * - Per-session magnetic interference smoke-alarm reports via [MagneticInterferenceEvaluator].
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
    @Volatile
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

        val handlerThread = HandlerThread("qibla-heading-sensor").apply { start() }
        val handler = Handler(handlerThread.looper)
        val isClosed = AtomicBoolean(false)
        val providerLock = Any()
        val activeListener = AtomicReference<SensorEventListener?>(null)
        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        var lastEmittedNanos = 0L
        var nextProvider = 0
        val lastReadingNanos = AtomicLong(SystemClock.elapsedRealtimeNanos())
        var lastIsTooTilted = false

        fun startNextProvider() {
            synchronized(providerLock) {
                activeListener.getAndSet(null)?.let(manager::unregisterListener)
                lastEmittedNanos = 0L
                if (isClosed.get()) return
                while (nextProvider < providers.size) {
                    val (provider, sensors) = providers[nextProvider++]
                    val gravity = FloatArray(3)
                    val mag = FloatArray(3)
                    var gravityNanos: Long? = null
                    var magNanos: Long? = null
                    var magQuality = HeadingAccuracy.UNKNOWN
                    val primaryTracker = SensorEventClockTracker(maxAgeNanos = HEADING_PROVIDER_TIMEOUT_NANOS)
                    val secondaryTracker = SensorEventClockTracker(maxAgeNanos = HEADING_PROVIDER_TIMEOUT_NANOS)
                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            if (isClosed.get() || activeListener.get() !== this) return
                            val nowNanos = SystemClock.elapsedRealtimeNanos()
                            val isRaw = provider == HeadingProviderType.ACCEL_MAG_RAW
                            val tracker = if (isRaw &&
                                event.sensor.type != Sensor.TYPE_GRAVITY &&
                                event.sensor.type != Sensor.TYPE_ACCELEROMETER
                            ) {
                                secondaryTracker
                            } else {
                                primaryTracker
                            }
                            val freshnessTs = tracker.freshnessNanos(event.timestamp, nowNanos) ?: return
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
                            if (freshnessTs <= lastEmittedNanos) return
                            lastReadingNanos.set(nowNanos)
                            lastEmittedNanos = freshnessTs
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
                    activeListener.set(listener)
                    if (sensors.all { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI, handler) }) {
                        lastReadingNanos.set(SystemClock.elapsedRealtimeNanos())
                        return
                    }
                    manager.unregisterListener(listener)
                    activeListener.set(null)
                }
                close()
            }
        }

        try {
            startNextProvider()
            val watchdog = launch {
                while (!isClosed.get() && activeListener.get() != null && nextProvider < providers.size) {
                    delay(250)
                    if (SystemClock.elapsedRealtimeNanos() - lastReadingNanos.get() >= HEADING_PROVIDER_TIMEOUT_NANOS) {
                        startNextProvider()
                    }
                }
            }
            awaitClose {
                isClosed.set(true)
                watchdog.cancel()
            }
        } finally {
            isClosed.set(true)
            synchronized(providerLock) {
                activeListener.getAndSet(null)?.let(manager::unregisterListener)
            }
            latestVectorAzimuth = null
            handlerThread.quitSafely()
        }
    }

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

        val evaluator = MagneticInterferenceEvaluator(includeReasons = false)
        val isClosed = AtomicBoolean(false)
        val switchLock = Any()
        val handlerThread = HandlerThread("qibla-mag-health").apply { start() }
        val handler = Handler(handlerThread.looper)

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
        val activeMagType = AtomicInteger(magSensor.type)
        val lastValidMagneticNanos = AtomicLong(SystemClock.elapsedRealtimeNanos())
        val gravityTracker = SensorEventClockTracker(maxAgeNanos = HEADING_PROVIDER_TIMEOUT_NANOS)
        val gameTracker = SensorEventClockTracker(maxAgeNanos = HEADING_PROVIDER_TIMEOUT_NANOS)
        val magTracker = SensorEventClockTracker(maxAgeNanos = HEADING_PROVIDER_TIMEOUT_NANOS)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (isClosed.get()) return
                val nowNanos = SystemClock.elapsedRealtimeNanos()
                val tracker = when (event.sensor.type) {
                    Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> gravityTracker
                    Sensor.TYPE_GAME_ROTATION_VECTOR -> gameTracker
                    else -> magTracker
                }
                if (tracker.freshnessNanos(event.timestamp, nowNanos) == null) return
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
                        val expectedMagType = activeMagType.get()
                        if (event.sensor.type != expectedMagType) return
                        val useUncalibrated = expectedMagType == Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED
                        if (event.values.size < (if (useUncalibrated) 6 else 3)) return
                        val validField = copyMagneticField(event, correctedMagVec)
                        if (validField) lastValidMagneticNanos.set(nowNanos)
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
                                reasons = emptyList(),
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

        fun switchToCalibrated(): Boolean = synchronized(switchLock) {
            if (isClosed.get() || calibratedMag == null || activeMagType.get() == calibratedMag.type) return@synchronized false
            if (!manager.registerListener(listener, calibratedMag, SensorManager.SENSOR_DELAY_GAME, handler)) {
                return@synchronized false
            }
            manager.unregisterListener(listener, magSensor)
            activeMagType.set(calibratedMag.type)
            magTracker.reset()
            evaluator.reset()
            turnComparison.reset()
            true
        }

        try {
            if (!manager.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_GAME, handler) &&
                !switchToCalibrated()
            ) {
                close()
                return@callbackFlow
            }
            gravitySensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME, handler) }
            gameRotSensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME, handler) }

            val watchdog = launch {
                while (!isClosed.get() && calibratedMag != null && activeMagType.get() != calibratedMag.type) {
                    delay(250)
                    if (SystemClock.elapsedRealtimeNanos() - lastValidMagneticNanos.get() >= HEADING_PROVIDER_TIMEOUT_NANOS) {
                        switchToCalibrated()
                        break
                    }
                }
            }
            awaitClose {
                isClosed.set(true)
                watchdog.cancel()
            }
        } finally {
            synchronized(switchLock) {
                isClosed.set(true)
                manager.unregisterListener(listener)
            }
            handlerThread.quitSafely()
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
