package com.islamnotify.qibla.data.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.core.content.ContextCompat
import com.google.android.gms.location.DeviceOrientation
import com.google.android.gms.location.DeviceOrientationListener
import com.google.android.gms.location.DeviceOrientationRequest
import com.google.android.gms.location.FusedOrientationProviderClient
import com.google.android.gms.location.LocationServices
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.MagneticHealth
import com.islamnotify.qibla.domain.sensor.DeclinationHelper
import com.islamnotify.qibla.domain.sensor.DeviceSensorCapabilities
import com.islamnotify.qibla.domain.sensor.HeadingProviderType
import com.islamnotify.qibla.domain.sensor.HeadingReading
import com.islamnotify.qibla.domain.sensor.MagneticExpectation
import com.islamnotify.qibla.domain.sensor.MagneticHealthReport
import com.islamnotify.qibla.domain.sensor.MagneticInterferenceEvaluator
import com.islamnotify.qibla.domain.sensor.MagneticSample
import com.islamnotify.qibla.domain.sensor.TiltGuard
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/**
 * Headless Android sensor engine providing:
 * - Cascaded heading readings (`FusedOrientationProviderClient` -> `TYPE_ROTATION_VECTOR` ->
 *   `TYPE_GEOMAGNETIC_ROTATION_VECTOR` -> `TYPE_ACCELEROMETER + TYPE_MAGNETIC_FIELD`).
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

    /**
     * `DeviceOrientation` in `play-services-location:21.3.0` does not expose a flag indicating
     * whether Play Services internally applied magnetic declination. FOP uses the device's own
     * location automatically when available (there is no `Location` setter on
     * `DeviceOrientationRequest`). We default this flag to `point?.isValid() == true` in
     * [updateLocation]; callers who know the user manually pinned a remote location while device
     * location is absent can override it via [setFopLocationAvailable].
     */
    @Volatile
    private var isFopLocationAvailable: Boolean = false

    @Volatile
    private var displayRotation: Int = Surface.ROTATION_0

    /** Returns detected hardware and virtual sensor capabilities. */
    fun capabilities(): DeviceSensorCapabilities = capabilityDetector.detect()

    /**
     * Updates the World Magnetic Model expectation for [point] (or clears it when `null` or invalid).
     *
     * Note: Play Services `FusedOrientationProviderClient` uses the device's own location
     * automatically. Callers **must** control `isFopLocationAvailable` explicitly via
     * [setFopLocationAvailable] based on actual device location availability, never manual remote pins.
     */
    fun updateLocation(point: GeoPoint?, altitudeMeters: Float = 0f) {
        if (point == null || !point.isValid()) {
            currentExpectation = null
            return
        }
        currentExpectation = geomagneticModelProvider.expectationFor(point, altitudeMeters)
    }

    /** Explicitly sets whether Play Services FOP is expected to have device location for True North. */
    fun setFopLocationAvailable(available: Boolean) {
        isFopLocationAvailable = available
    }

    /** Updates the current display rotation (`Surface.ROTATION_*`) for portrait-safe remapping. */
    fun updateDisplayRotation(surfaceRotation: Int) {
        displayRotation = surfaceRotation
    }

    /**
     * Cold flow of device heading readings using the best available provider cascade.
     *
     * All Play Services and `SensorManager` listeners are unregistered automatically on cancellation.
     */
    fun headingReadings(): Flow<HeadingReading> = callbackFlow {
        val manager = sensorManager
        val isClosed = AtomicBoolean(false)
        val fallbackStarted = AtomicBoolean(false)
        val hasFopEmitted = AtomicBoolean(false)
        var fopWatchdogJob: Job? = null

        var fopClient: FusedOrientationProviderClient? = null
        var fopListener: DeviceOrientationListener? = null
        var activeSensorListener: SensorEventListener? = null

        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)
        val inclinationMatrix = FloatArray(9)
        var lastIsTooTilted = false

        fun emitHeading(
            rawAzimuthDeg: Double,
            provider: HeadingProviderType,
            conservativeErrorDeg: Double?,
            pitchDeg: Double,
            rollDeg: Double,
            timestampNanos: Long,
        ) {
            if (isClosed.get() || !rawAzimuthDeg.isFinite()) return
            val fopLoc = isFopLocationAvailable
            val declination = currentExpectation?.declinationDeg
            val trueNorthHeading = DeclinationHelper.toTrueNorth(
                rawHeadingDeg = rawAzimuthDeg,
                provider = provider,
                isFopLocationAvailable = fopLoc,
                declinationDeg = declination,
            )
            val isCorrected = DeclinationHelper.isTrueNorthCorrected(
                provider = provider,
                isFopLocationAvailable = fopLoc,
                declinationDeg = declination,
            )
            val safePitch = if (pitchDeg.isFinite()) pitchDeg else 0.0
            val safeRoll = if (rollDeg.isFinite()) rollDeg else 0.0
            val isTilted = TiltGuard.isTooTilted(
                pitchDeg = safePitch,
                rollDeg = safeRoll,
                wasTilted = lastIsTooTilted,
            )
            lastIsTooTilted = isTilted
            trySend(
                HeadingReading(
                    trueNorthHeadingDeg = trueNorthHeading,
                    conservativeErrorDeg = conservativeErrorDeg?.takeIf { it.isFinite() },
                    provider = provider,
                    isTrueNorthCorrected = isCorrected,
                    pitchDeg = safePitch,
                    rollDeg = safeRoll,
                    isTooTilted = isTilted,
                    timestampNanos = timestampNanos,
                ),
            )
        }

        fun startAospFallback() {
            if (isClosed.get() || !fallbackStarted.compareAndSet(false, true)) return
            if (manager == null) return

            val rotationVector = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            val geoRotationVector = manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
            val accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val mag = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

            when {
                rotationVector != null || geoRotationVector != null -> {
                    val sensor = rotationVector ?: geoRotationVector!!
                    val provider = if (rotationVector != null) {
                        HeadingProviderType.ROTATION_VECTOR
                    } else {
                        HeadingProviderType.GEOMAGNETIC_ROTATION_VECTOR
                    }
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
                            emitHeading(
                                rawAzimuthDeg = extracted.azimuthDeg,
                                provider = provider,
                                conservativeErrorDeg = null,
                                pitchDeg = extracted.pitchDeg,
                                rollDeg = extracted.rollDeg,
                                timestampNanos = event.timestamp,
                            )
                        }

                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    activeSensorListener = listener
                    manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
                }

                accel != null && mag != null -> {
                    val lastAccel = FloatArray(3)
                    val lastMag = FloatArray(3)
                    var hasAccel = false
                    var hasMag = false

                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            if (isClosed.get()) return
                            when (event.sensor.type) {
                                Sensor.TYPE_ACCELEROMETER -> {
                                    if (event.values.size < 3) return
                                    lastAccel[0] = event.values[0]
                                    lastAccel[1] = event.values[1]
                                    lastAccel[2] = event.values[2]
                                    hasAccel = true
                                }
                                Sensor.TYPE_MAGNETIC_FIELD -> {
                                    if (event.values.size < 3) return
                                    lastMag[0] = event.values[0]
                                    lastMag[1] = event.values[1]
                                    lastMag[2] = event.values[2]
                                    hasMag = true
                                }
                                else -> return
                            }
                            if (!hasAccel || !hasMag) return
                            val ok = try {
                                SensorManager.getRotationMatrix(
                                    rotationMatrix,
                                    inclinationMatrix,
                                    lastAccel,
                                    lastMag,
                                )
                            } catch (_: Throwable) {
                                false
                            }
                            if (!ok) return
                            val extracted = extractOrientationDegrees(
                                rotationMatrix = rotationMatrix,
                                remappedMatrix = remappedMatrix,
                                outAngles = orientationAngles,
                                surfaceRotation = displayRotation,
                            ) ?: return
                            emitHeading(
                                rawAzimuthDeg = extracted.azimuthDeg,
                                provider = HeadingProviderType.ACCEL_MAG_RAW,
                                conservativeErrorDeg = null,
                                pitchDeg = extracted.pitchDeg,
                                rollDeg = extracted.rollDeg,
                                timestampNanos = event.timestamp,
                            )
                        }

                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    activeSensorListener = listener
                    manager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
                    manager.registerListener(listener, mag, SensorManager.SENSOR_DELAY_UI)
                }
            }
        }

        // Priority 1: Google Play Services FusedOrientationProviderClient.
        try {
            val client = LocationServices.getFusedOrientationProviderClient(appContext)
            fopClient = client
            val request = DeviceOrientationRequest.Builder(
                DeviceOrientationRequest.OUTPUT_PERIOD_DEFAULT,
            ).build()
            val listener = DeviceOrientationListener { orientation: DeviceOrientation ->
                if (isClosed.get()) return@DeviceOrientationListener
                if (hasFopEmitted.compareAndSet(false, true)) {
                    fopWatchdogJob?.cancel()
                }
                val attitude = orientation.attitude
                val pitchRoll = if (attitude.size >= 4) {
                    try {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, attitude)
                        extractOrientationDegrees(
                            rotationMatrix = rotationMatrix,
                            remappedMatrix = remappedMatrix,
                            outAngles = orientationAngles,
                            surfaceRotation = displayRotation,
                        )
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
                val conservativeError = if (orientation.hasConservativeHeadingErrorDegrees()) {
                    orientation.conservativeHeadingErrorDegrees.toDouble()
                } else {
                    null
                }
                val adjustedFopHeading = adjustHeadingForDisplayRotation(
                    headingDeg = orientation.headingDegrees.toDouble(),
                    surfaceRotation = displayRotation,
                )
                emitHeading(
                    rawAzimuthDeg = adjustedFopHeading,
                    provider = HeadingProviderType.FUSED_ORIENTATION_PROVIDER,
                    conservativeErrorDeg = conservativeError,
                    pitchDeg = pitchRoll?.pitchDeg ?: 0.0,
                    rollDeg = pitchRoll?.rollDeg ?: 0.0,
                    timestampNanos = orientation.elapsedRealtimeNs,
                )
            }
            fopListener = listener
            val executor = ContextCompat.getMainExecutor(appContext)
            fopWatchdogJob = launch {
                delay(FOP_FIRST_READING_TIMEOUT_MS)
                if (!isClosed.get() && !hasFopEmitted.get()) {
                    startAospFallback()
                }
            }
            client.requestOrientationUpdates(request, executor, listener)
                .addOnFailureListener(executor) {
                    fopWatchdogJob?.cancel()
                    startAospFallback()
                }
                .addOnCanceledListener(executor) {
                    fopWatchdogJob?.cancel()
                    startAospFallback()
                }
        } catch (_: Throwable) {
            fopWatchdogJob?.cancel()
            startAospFallback()
        }

        awaitClose {
            isClosed.set(true)
            fopWatchdogJob?.cancel()
            val listenerToRemove = fopListener
            val clientToClean = fopClient
            if (listenerToRemove != null && clientToClean != null) {
                try {
                    clientToClean.removeOrientationUpdates(listenerToRemove)
                } catch (_: Throwable) {
                    // Best-effort cleanup if Play Services became unavailable.
                }
            }
            activeSensorListener?.let { listener ->
                manager?.unregisterListener(listener)
            }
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

        val evaluator = MagneticInterferenceEvaluator()
        val isClosed = AtomicBoolean(false)
        val useUncalibrated = uncalibratedMag != null

        val gravitySensor = manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gameRotSensor = if (caps.hasRealGyroscope) {
            manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        } else {
            null
        }

        var latestGravity: FloatArray? = null
        val correctedMagVec = FloatArray(3)
        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val inclinationMatrix = FloatArray(9)
        val orientationAngles = FloatArray(3)

        var latestGameAzimuthDeg: Double? = null
        var latestGamePitchDeg: Double = 0.0
        var latestGameRollDeg: Double = 0.0
        var turnAnchorGyroDeg: Double? = null
        var turnAnchorMagDeg: Double? = null

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (isClosed.get()) return
                when (event.sensor.type) {
                    Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                        if (event.values.size < 3) return
                        val buf = latestGravity ?: FloatArray(3).also { latestGravity = it }
                        buf[0] = event.values[0]
                        buf[1] = event.values[1]
                        buf[2] = event.values[2]
                    }

                    Sensor.TYPE_GAME_ROTATION_VECTOR -> {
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
                        latestGameAzimuthDeg = AngleMath.normalizeDegrees(extracted.azimuthDeg)
                        latestGamePitchDeg = extracted.pitchDeg
                        latestGameRollDeg = extracted.rollDeg
                    }

                    Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, Sensor.TYPE_MAGNETIC_FIELD -> {
                        if (event.values.size < 3) return
                        val hasBias = useUncalibrated && event.values.size >= 6
                        val sample = MagneticSample(
                            rawX = event.values[0],
                            rawY = event.values[1],
                            rawZ = event.values[2],
                            biasX = if (hasBias) event.values[3] else 0f,
                            biasY = if (hasBias) event.values[4] else 0f,
                            biasZ = if (hasBias) event.values[5] else 0f,
                            isUncalibrated = hasBias,
                            timestampNanos = event.timestamp,
                        )

                        // Optional gyro-vs-magnetometer turn cross-check when gravity & real gyro exist.
                        // Skip whenever device is steeply tilted to avoid gimbal-lock false jams.
                        val gravity = latestGravity
                        val gyroAz = latestGameAzimuthDeg
                        if (gravity != null && gyroAz != null) {
                            if (TiltGuard.isTooTilted(latestGamePitchDeg, latestGameRollDeg)) {
                                turnAnchorGyroDeg = null
                                turnAnchorMagDeg = null
                            } else {
                                correctedMagVec[0] = sample.rawX - sample.biasX
                                correctedMagVec[1] = sample.rawY - sample.biasY
                                correctedMagVec[2] = sample.rawZ - sample.biasZ
                                val magOrientation = computeMagOrientationDegrees(
                                    gravity = gravity,
                                    mag = correctedMagVec,
                                    rotationMatrix = rotationMatrix,
                                    remappedMatrix = remappedMatrix,
                                    inclinationMatrix = inclinationMatrix,
                                    outAngles = orientationAngles,
                                    surfaceRotation = displayRotation,
                                )
                                if (magOrientation == null ||
                                    TiltGuard.isTooTilted(magOrientation.pitchDeg, magOrientation.rollDeg)
                                ) {
                                    turnAnchorGyroDeg = null
                                    turnAnchorMagDeg = null
                                } else {
                                    val magAz = AngleMath.normalizeDegrees(magOrientation.azimuthDeg)
                                    val anchorGyro = turnAnchorGyroDeg
                                    val anchorMag = turnAnchorMagDeg
                                    if (anchorGyro == null || anchorMag == null) {
                                        turnAnchorGyroDeg = gyroAz
                                        turnAnchorMagDeg = magAz
                                    } else {
                                        val gyroDelta = AngleMath.shortestAngleDelta(anchorGyro, gyroAz)
                                        if (kotlin.math.abs(gyroDelta) >= MagneticInterferenceEvaluator.GYRO_MIN_TURN_DEG) {
                                            val magDelta = AngleMath.shortestAngleDelta(anchorMag, magAz)
                                            evaluator.recordTurnComparison(
                                                gyroDeltaDeg = gyroDelta,
                                                magDeltaDeg = magDelta,
                                                timestampNanos = event.timestamp,
                                            )
                                            turnAnchorGyroDeg = gyroAz
                                            turnAnchorMagDeg = magAz
                                        }
                                    }
                                }
                            }
                        }

                        val report = evaluator.evaluate(
                            sample = sample,
                            expectation = currentExpectation,
                            gravityVector = latestGravity,
                        )
                        trySend(report)
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        manager.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_UI)
        gravitySensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        gameRotSensor?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }

        awaitClose {
            isClosed.set(true)
            manager.unregisterListener(listener)
            evaluator.reset()
        }
    }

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

    internal companion object {
        const val FOP_FIRST_READING_TIMEOUT_MS = 3_000L

        internal fun adjustHeadingForDisplayRotation(
            headingDeg: Double,
            surfaceRotation: Int,
        ): Double {
            if (!headingDeg.isFinite()) return headingDeg
            val offset = when (surfaceRotation) {
                Surface.ROTATION_90 -> 90.0
                Surface.ROTATION_180 -> 180.0
                Surface.ROTATION_270 -> 270.0
                else -> 0.0
            }
            return AngleMath.normalizeDegrees(headingDeg + offset)
        }
    }
}
