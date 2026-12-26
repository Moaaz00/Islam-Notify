package com.islamnotify.qibla.domain.sensor

import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.MagneticHealth
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt

/**
 * Stateful per-session magnetic interference smoke-alarm evaluator (pure Kotlin, zero Android deps).
 *
 * Combines the available checks:
 * 1. Bias-corrected field magnitude `|B|` vs WMM expectation (±15% clean / ±30% caution / >±30% jammed),
 *    or fallback sanity range `20..70 µT` when no location expectation is available.
 * 2. Magnetic dip (inclination) error against expected inclination when gravity is provided.
 *    Convention: Earth's field points **downward** in the Northern Hemisphere (`+` inclination) and
 *    **upward** in the Southern Hemisphere (`-` inclination). Android's `TYPE_ACCELEROMETER` /
 *    `TYPE_GRAVITY` points **upward** `(0, 0, +9.81)` when flat face-up on a table, so
 *    `sin(inclination) = -dot(B, gravityUnit) / |B|`.
 *    Inclination error alone is capped at `CAUTION` (amber) so budget sensors with large Z-axis
 *    hard-iron offsets or concrete slabs do not trigger false `JAMMED` (red) alarms when `|B|` is
 *    normal. Corroborated 3D distortion (BOTH `|B|` error `> 20%` AND dip error `> 25°`) escalates
 *    to `JAMMED` (red).
 * 3. Sliding-window magnitude swing (`max - min`) while rotating to detect soft-iron distortion.
 * 4. Hard-iron bias jump relative to the session's initial uncalibrated bias estimate.
 * 5. Optional gyro-vs-magnetometer turn cross-check via [recordTurnComparison].
 * 6. Agreement between the platform's fused azimuth and a contemporaneous direct magnetic reading.
 */
class MagneticInterferenceEvaluator(
    private val windowSize: Int = DEFAULT_WINDOW_SIZE,
    private val includeReasons: Boolean = true,
) {
    init {
        require(windowSize >= 2) { "windowSize must be >= 2, was $windowSize" }
    }

    private val magnitudeWindow = ArrayDeque<Double>(windowSize)
    private val biasWindow = ArrayDeque<Triple<Float, Float, Float>>(windowSize)
    private var lastMagnitudeHealth: MagneticHealth = MagneticHealth.CLEAN
    private var lastInclinationHealth: MagneticHealth = MagneticHealth.CLEAN
    private var lastCorroboratedJammed: Boolean = false
    private var lastVarianceHealth: MagneticHealth = MagneticHealth.CLEAN
    private var lastBiasHealth: MagneticHealth = MagneticHealth.CLEAN
    private var lastGyroMagMismatchDeg: Double? = null
    private var lastGyroMagMismatchTimestampNanos: Long? = null
    private var cleanSamplesSinceGyroMismatch: Int = 0

    /**
     * Evaluates a single [sample] against optional WMM [expectation] and optional [gravityVector]
     * (Android accelerometer/gravity convention: `(0, 0, +9.81)` when flat face-up).
     */
    fun evaluate(
        sample: MagneticSample,
        expectation: MagneticExpectation? = null,
        gravityVector: FloatArray? = null,
        vectorHeadingDeltaDeg: Double? = null,
    ): MagneticHealthReport {
        val bx: Double
        val by: Double
        val bz: Double
        if (sample.isUncalibrated) {
            if (!sample.rawX.isFinite() || !sample.rawY.isFinite() || !sample.rawZ.isFinite() ||
                !sample.biasX.isFinite() || !sample.biasY.isFinite() || !sample.biasZ.isFinite()
            ) {
                return unavailableReport(expectation, "Non-finite uncalibrated magnetic sample")
            }
            bx = (sample.rawX - sample.biasX).toDouble()
            by = (sample.rawY - sample.biasY).toDouble()
            bz = (sample.rawZ - sample.biasZ).toDouble()
        } else {
            if (!sample.rawX.isFinite() || !sample.rawY.isFinite() || !sample.rawZ.isFinite()) {
                return unavailableReport(expectation, "Non-finite magnetic sample")
            }
            bx = sample.rawX.toDouble()
            by = sample.rawY.toDouble()
            bz = sample.rawZ.toDouble()
        }

        val magnitude = sqrt(bx * bx + by * by + bz * bz)
        if (!magnitude.isFinite()) {
            return unavailableReport(expectation, "Non-finite magnetic field magnitude")
        }

        var health = MagneticHealth.CLEAN
        val reasons: MutableList<String>? = if (includeReasons) mutableListOf() else null

        fun escalate(candidate: MagneticHealth) {
            if (severityOf(candidate) > severityOf(health)) {
                health = candidate
            }
        }

        // The horizontal field establishes north. Total intensity can be normal near a magnetic pole.
        expectation?.horizontalMicroTesla?.let { horizontal ->
            when {
                horizontal < MIN_HORIZONTAL_FIELD_UT -> {
                    escalate(MagneticHealth.JAMMED)
                    if (reasons != null) reasons.add("Magnetic blackout zone")
                }
                horizontal < CAUTION_HORIZONTAL_FIELD_UT -> {
                    escalate(MagneticHealth.CAUTION)
                    if (reasons != null) reasons.add("Weak horizontal magnetic field")
                }
            }
        }

        // 1. Magnitude vs expectation (Schmitt-trigger hysteresis prevents boundary chatter).
        val expectedUt = expectation?.expectedMicroTesla
        val hasValidExpectedUt = expectedUt != null && expectedUt.isFinite() && expectedUt > 0.0
        val relativeError: Double? = if (hasValidExpectedUt) {
            abs(magnitude - expectedUt!!) / expectedUt
        } else {
            null
        }
        if (relativeError != null && expectedUt != null) {
            val nextMagHealth = evaluateMagnitudeHealth(relativeError, lastMagnitudeHealth)
            lastMagnitudeHealth = nextMagHealth
            when (nextMagHealth) {
                MagneticHealth.JAMMED -> {
                    escalate(MagneticHealth.JAMMED)
                    if (reasons != null) {
                        reasons.add(
                            "Field magnitude ${fmt(magnitude)} µT deviates ${fmt(relativeError * 100.0)}% from expected ${fmt(expectedUt)} µT (>30%)",
                        )
                    }
                }
                MagneticHealth.CAUTION -> {
                    escalate(MagneticHealth.CAUTION)
                    if (reasons != null) {
                        reasons.add(
                            "Field magnitude ${fmt(magnitude)} µT deviates ${fmt(relativeError * 100.0)}% from expected ${fmt(expectedUt)} µT (>15%)",
                        )
                    }
                }
                MagneticHealth.CLEAN, MagneticHealth.UNAVAILABLE -> Unit
            }
        } else if (magnitude < FALLBACK_MIN_MICRO_TESLA || magnitude > FALLBACK_MAX_MICRO_TESLA) {
            lastMagnitudeHealth = MagneticHealth.JAMMED
            escalate(MagneticHealth.JAMMED)
            if (reasons != null) {
                reasons.add(
                    "Field magnitude ${fmt(magnitude)} µT outside sanity range ${FALLBACK_MIN_MICRO_TESLA.toInt()}..${FALLBACK_MAX_MICRO_TESLA.toInt()} µT",
                )
            }
        } else {
            lastMagnitudeHealth = MagneticHealth.CLEAN
        }

        // 2. Dip / inclination error (capped at CAUTION alone; corroborated 3D check below escalates to JAMMED).
        var inclinationErrorDeg: Double? = null
        val expectedInclination = expectation?.expectedInclinationDeg
        if (gravityVector != null &&
            gravityVector.size >= 3 &&
            expectedInclination != null &&
            expectedInclination.isFinite() &&
            magnitude > MIN_VECTOR_NORM
        ) {
            val gx = gravityVector[0].toDouble()
            val gy = gravityVector[1].toDouble()
            val gz = gravityVector[2].toDouble()
            val gMag = sqrt(gx * gx + gy * gy + gz * gz)
            if (gMag.isFinite() && gMag > MIN_VECTOR_NORM) {
                // gravityUnit points UP (Android accelerometer/gravity convention).
                // Earth's field points DOWN in Northern Hemisphere (+inclination), so dot(B, gravityUnit) < 0.
                val dotBG = bx * (gx / gMag) + by * (gy / gMag) + bz * (gz / gMag)
                val sinInclination = (-dotBG / magnitude).coerceIn(-1.0, 1.0)
                val horizontal = magnitude * sqrt((1.0 - sinInclination * sinInclination).coerceAtLeast(0.0))
                when {
                    horizontal < MIN_HORIZONTAL_FIELD_UT -> {
                        escalate(MagneticHealth.JAMMED)
                        if (reasons != null) reasons.add("Measured horizontal field is too weak for a heading")
                    }
                    horizontal < CAUTION_HORIZONTAL_FIELD_UT -> {
                        escalate(MagneticHealth.CAUTION)
                        if (reasons != null) reasons.add("Measured horizontal field is weak")
                    }
                }
                val measuredInclinationDeg = Math.toDegrees(asin(sinInclination))
                val error = abs(measuredInclinationDeg - expectedInclination)
                inclinationErrorDeg = error
                val nextIncHealth = evaluateInclinationHealth(error, lastInclinationHealth)
                lastInclinationHealth = nextIncHealth
                if (nextIncHealth == MagneticHealth.CAUTION) {
                    escalate(MagneticHealth.CAUTION)
                    if (reasons != null) {
                        reasons.add(
                            "Inclination ${fmt(measuredInclinationDeg)}° differs by ${fmt(error)}° from expected ${fmt(expectedInclination)}°",
                        )
                    }
                }
            }
        }

        // 2b. Corroborated 3D distortion: BOTH magnitude (>20%, exit <16%) AND inclination (>25°, exit <18°) degraded.
        if (relativeError != null && inclinationErrorDeg != null) {
            val isCorroborated = if (lastCorroboratedJammed) {
                relativeError >= CORROBORATED_EXIT_RELATIVE_TOLERANCE &&
                    inclinationErrorDeg >= INCLINATION_JAMMED_EXIT_ERROR_DEG
            } else {
                relativeError > CAUTION_RELATIVE_TOLERANCE &&
                    inclinationErrorDeg > INCLINATION_JAMMED_ERROR_DEG
            }
            lastCorroboratedJammed = isCorroborated
            if (isCorroborated) {
                escalate(MagneticHealth.JAMMED)
                if (reasons != null) {
                    reasons.add(
                        "3D field distortion: |B| deviates ${fmt(relativeError * 100.0)}% (>20%) and dip differs by ${fmt(inclinationErrorDeg)}° (>25°)",
                    )
                }
            }
        } else {
            lastCorroboratedJammed = false
        }

        // 3. Soft-iron variance swing across recent magnitude window.
        if (magnitudeWindow.size >= windowSize) {
            magnitudeWindow.removeFirst()
        }
        magnitudeWindow.addLast(magnitude)

        var fieldVariance: Double? = null
        if (magnitudeWindow.size >= 2) {
            var minVal = Double.POSITIVE_INFINITY
            var maxVal = Double.NEGATIVE_INFINITY
            for (v in magnitudeWindow) {
                if (v < minVal) minVal = v
                if (v > maxVal) maxVal = v
            }
            val swing = maxVal - minVal
            fieldVariance = swing
            val nextVarianceHealth = evaluateVarianceHealth(swing, lastVarianceHealth)
            lastVarianceHealth = nextVarianceHealth
            when (nextVarianceHealth) {
                MagneticHealth.JAMMED -> {
                    escalate(MagneticHealth.JAMMED)
                    if (reasons != null) {
                        reasons.add(
                            "Soft-iron field swing ${fmt(swing)} µT exceeds ${VARIANCE_JAMMED_MICRO_TESLA.toInt()} µT",
                        )
                    }
                }
                MagneticHealth.CAUTION -> {
                    escalate(MagneticHealth.CAUTION)
                    if (reasons != null) {
                        reasons.add(
                            "Soft-iron field swing ${fmt(swing)} µT exceeds ${VARIANCE_CAUTION_MICRO_TESLA.toInt()} µT",
                        )
                    }
                }
                MagneticHealth.CLEAN, MagneticHealth.UNAVAILABLE -> Unit
            }
        }

        // 4. Hard-iron bias jump for uncalibrated samples (rolling window decays cleanly after
        // HAL convergence from (0,0,0) or after removing a magnetic case).
        if (sample.isUncalibrated) {
            var maxBiasDelta = 0.0
            for (prev in biasWindow) {
                val dbx = (sample.biasX - prev.first).toDouble()
                val dby = (sample.biasY - prev.second).toDouble()
                val dbz = (sample.biasZ - prev.third).toDouble()
                val delta = sqrt(dbx * dbx + dby * dby + dbz * dbz)
                if (delta > maxBiasDelta) {
                    maxBiasDelta = delta
                }
            }
            if (biasWindow.size >= windowSize) {
                biasWindow.removeFirst()
            }
            biasWindow.addLast(Triple(sample.biasX, sample.biasY, sample.biasZ))
            val nextBiasHealth = evaluateBiasHealth(maxBiasDelta, lastBiasHealth)
            lastBiasHealth = nextBiasHealth
            when (nextBiasHealth) {
                MagneticHealth.JAMMED -> {
                    escalate(MagneticHealth.JAMMED)
                    if (reasons != null) {
                        reasons.add(
                            "Hard-iron bias jumped ${fmt(maxBiasDelta)} µT (>${BIAS_JUMP_JAMMED_MICRO_TESLA.toInt()} µT)",
                        )
                    }
                }
                MagneticHealth.CAUTION -> {
                    escalate(MagneticHealth.CAUTION)
                    if (reasons != null) {
                        reasons.add(
                            "Hard-iron bias jumped ${fmt(maxBiasDelta)} µT (>${BIAS_JUMP_CAUTION_MICRO_TESLA.toInt()} µT)",
                        )
                    }
                }
                MagneticHealth.CLEAN, MagneticHealth.UNAVAILABLE -> Unit
            }
        }

        // 5. Gyro-vs-magnetometer cross-check from latest significant turn (expires after TTL).
        val recordedTs = lastGyroMagMismatchTimestampNanos
        if (lastGyroMagMismatchDeg != null) {
            val clockValidForward = recordedTs != null && sample.timestampNanos > recordedTs
            val expiredByTime = clockValidForward &&
                (sample.timestampNanos - recordedTs!!) >= GYRO_MAG_MISMATCH_TTL_NANOS
            val expiredBySamples = !clockValidForward &&
                cleanSamplesSinceGyroMismatch >= GYRO_MAG_MISMATCH_TTL_SAMPLES
            if (expiredByTime || expiredBySamples) {
                lastGyroMagMismatchDeg = null
                lastGyroMagMismatchTimestampNanos = null
                cleanSamplesSinceGyroMismatch = 0
            } else if (!clockValidForward) {
                cleanSamplesSinceGyroMismatch++
            }
        }
        val mismatch = lastGyroMagMismatchDeg
        if (mismatch != null) {
            when {
                mismatch >= GYRO_MAG_JAMMED_MISMATCH_DEG -> {
                    escalate(MagneticHealth.JAMMED)
                    if (reasons != null) {
                        reasons.add(
                            "Gyro vs magnetometer turn mismatch ${fmt(mismatch)}° (>=${GYRO_MAG_JAMMED_MISMATCH_DEG.toInt()}°)",
                        )
                    }
                }
                mismatch >= GYRO_MAG_CAUTION_MISMATCH_DEG -> {
                    escalate(MagneticHealth.CAUTION)
                    if (reasons != null) {
                        reasons.add(
                            "Gyro vs magnetometer turn mismatch ${fmt(mismatch)}° (>=${GYRO_MAG_CAUTION_MISMATCH_DEG.toInt()}°)",
                        )
                    }
                }
            }
        }

        val azimuthDisagreement = vectorHeadingDeltaDeg?.takeIf { it.isFinite() }?.let(::abs)
        if (azimuthDisagreement != null) {
            when {
                azimuthDisagreement >= 45.0 -> {
                    escalate(MagneticHealth.JAMMED)
                    if (reasons != null) reasons.add("Heading sources differ by ${fmt(azimuthDisagreement)}°")
                }
                azimuthDisagreement >= 25.0 -> {
                    escalate(MagneticHealth.CAUTION)
                    if (reasons != null) reasons.add("Heading sources differ by ${fmt(azimuthDisagreement)}°")
                }
            }
        }

        return MagneticHealthReport(
            health = health,
            measuredMicroTesla = magnitude,
            expectedMicroTesla = expectedUt?.takeIf { it.isFinite() && it > 0.0 },
            inclinationErrorDeg = inclinationErrorDeg,
            fieldVarianceMicroTesla = fieldVariance,
            gyroMagMismatchDeg = mismatch,
            reasons = reasons ?: emptyList(),
            geomagneticLocation = expectation?.location,
        )
    }

    /**
     * Records a gyro vs magnetometer turn comparison over the same interval.
     *
     * Turns smaller than [GYRO_MIN_TURN_DEG] are ignored to avoid sensor-noise false alarms.
     * Larger turns update the active mismatch used in subsequent [evaluate] calls until replaced,
     * cleared by [reset], or expired after [GYRO_MAG_MISMATCH_TTL_NANOS] (or
     * [GYRO_MAG_MISMATCH_TTL_SAMPLES] when no monotonic timestamp is supplied).
     */
    fun recordTurnComparison(
        gyroDeltaDeg: Double,
        magDeltaDeg: Double,
        timestampNanos: Long = 0L,
    ) {
        if (!gyroDeltaDeg.isFinite() || !magDeltaDeg.isFinite()) return
        if (abs(gyroDeltaDeg) < GYRO_MIN_TURN_DEG) return
        lastGyroMagMismatchDeg = abs(AngleMath.shortestAngleDelta(gyroDeltaDeg, magDeltaDeg))
        lastGyroMagMismatchTimestampNanos = timestampNanos.takeIf { it > 0L }
        cleanSamplesSinceGyroMismatch = 0
    }

    /** Clears sliding-window history, Schmitt-trigger health latches, bias window, and gyro-vs-mag mismatch state. */
    fun reset() {
        magnitudeWindow.clear()
        biasWindow.clear()
        lastMagnitudeHealth = MagneticHealth.CLEAN
        lastInclinationHealth = MagneticHealth.CLEAN
        lastCorroboratedJammed = false
        lastVarianceHealth = MagneticHealth.CLEAN
        lastBiasHealth = MagneticHealth.CLEAN
        lastGyroMagMismatchDeg = null
        lastGyroMagMismatchTimestampNanos = null
        cleanSamplesSinceGyroMismatch = 0
    }

    private fun evaluateMagnitudeHealth(
        relativeError: Double,
        previous: MagneticHealth,
    ): MagneticHealth = when (previous) {
        MagneticHealth.JAMMED -> when {
            relativeError < CLEAN_EXIT_RELATIVE_TOLERANCE -> MagneticHealth.CLEAN
            relativeError < JAMMED_EXIT_RELATIVE_TOLERANCE -> MagneticHealth.CAUTION
            else -> MagneticHealth.JAMMED
        }
        MagneticHealth.CAUTION -> when {
            relativeError > JAMMED_RELATIVE_TOLERANCE -> MagneticHealth.JAMMED
            relativeError < CLEAN_EXIT_RELATIVE_TOLERANCE -> MagneticHealth.CLEAN
            else -> MagneticHealth.CAUTION
        }
        else -> when {
            relativeError > JAMMED_RELATIVE_TOLERANCE -> MagneticHealth.JAMMED
            relativeError > CLEAN_RELATIVE_TOLERANCE -> MagneticHealth.CAUTION
            else -> MagneticHealth.CLEAN
        }
    }

    private fun evaluateInclinationHealth(
        errorDeg: Double,
        previous: MagneticHealth,
    ): MagneticHealth = when (previous) {
        MagneticHealth.CAUTION, MagneticHealth.JAMMED -> when {
            errorDeg < INCLINATION_CAUTION_EXIT_ERROR_DEG -> MagneticHealth.CLEAN
            else -> MagneticHealth.CAUTION
        }
        else -> when {
            errorDeg > INCLINATION_CAUTION_ERROR_DEG -> MagneticHealth.CAUTION
            else -> MagneticHealth.CLEAN
        }
    }

    private fun evaluateVarianceHealth(
        swing: Double,
        previous: MagneticHealth,
    ): MagneticHealth = when (previous) {
        MagneticHealth.JAMMED -> when {
            swing < VARIANCE_CAUTION_EXIT_MICRO_TESLA -> MagneticHealth.CLEAN
            swing < VARIANCE_JAMMED_EXIT_MICRO_TESLA -> MagneticHealth.CAUTION
            else -> MagneticHealth.JAMMED
        }
        MagneticHealth.CAUTION -> when {
            swing > VARIANCE_JAMMED_MICRO_TESLA -> MagneticHealth.JAMMED
            swing < VARIANCE_CAUTION_EXIT_MICRO_TESLA -> MagneticHealth.CLEAN
            else -> MagneticHealth.CAUTION
        }
        else -> when {
            swing > VARIANCE_JAMMED_MICRO_TESLA -> MagneticHealth.JAMMED
            swing > VARIANCE_CAUTION_MICRO_TESLA -> MagneticHealth.CAUTION
            else -> MagneticHealth.CLEAN
        }
    }

    private fun evaluateBiasHealth(
        maxBiasDelta: Double,
        previous: MagneticHealth,
    ): MagneticHealth = when (previous) {
        MagneticHealth.JAMMED -> when {
            maxBiasDelta < BIAS_JUMP_CAUTION_EXIT_MICRO_TESLA -> MagneticHealth.CLEAN
            maxBiasDelta < BIAS_JUMP_JAMMED_EXIT_MICRO_TESLA -> MagneticHealth.CAUTION
            else -> MagneticHealth.JAMMED
        }
        MagneticHealth.CAUTION -> when {
            maxBiasDelta > BIAS_JUMP_JAMMED_MICRO_TESLA -> MagneticHealth.JAMMED
            maxBiasDelta < BIAS_JUMP_CAUTION_EXIT_MICRO_TESLA -> MagneticHealth.CLEAN
            else -> MagneticHealth.CAUTION
        }
        else -> when {
            maxBiasDelta > BIAS_JUMP_JAMMED_MICRO_TESLA -> MagneticHealth.JAMMED
            maxBiasDelta > BIAS_JUMP_CAUTION_MICRO_TESLA -> MagneticHealth.CAUTION
            else -> MagneticHealth.CLEAN
        }
    }

    private fun unavailableReport(
        expectation: MagneticExpectation?,
        reason: String,
    ): MagneticHealthReport = MagneticHealthReport(
        health = MagneticHealth.UNAVAILABLE,
        measuredMicroTesla = null,
        expectedMicroTesla = expectation?.expectedMicroTesla?.takeIf { it.isFinite() && it > 0.0 },
        inclinationErrorDeg = null,
        fieldVarianceMicroTesla = null,
        gyroMagMismatchDeg = lastGyroMagMismatchDeg,
        reasons = if (includeReasons) listOf(reason) else emptyList(),
        geomagneticLocation = expectation?.location,
    )

    private fun severityOf(health: MagneticHealth): Int = when (health) {
        MagneticHealth.CLEAN -> 0
        MagneticHealth.CAUTION -> 1
        MagneticHealth.JAMMED -> 2
        MagneticHealth.UNAVAILABLE -> 3
    }

    private fun fmt(value: Double): String = "%.1f".format(java.util.Locale.US, value)

    companion object {
        const val DEFAULT_WINDOW_SIZE = 20
        const val CLEAN_EXIT_RELATIVE_TOLERANCE = 0.12
        const val CLEAN_RELATIVE_TOLERANCE = 0.15
        const val CORROBORATED_EXIT_RELATIVE_TOLERANCE = 0.16
        const val CAUTION_EXIT_RELATIVE_TOLERANCE = 0.17
        const val CAUTION_RELATIVE_TOLERANCE = 0.20
        const val JAMMED_EXIT_RELATIVE_TOLERANCE = 0.24
        const val JAMMED_RELATIVE_TOLERANCE = 0.30
        const val FALLBACK_MIN_MICRO_TESLA = 20.0
        const val FALLBACK_MAX_MICRO_TESLA = 70.0
        const val INCLINATION_CAUTION_EXIT_ERROR_DEG = 14.0
        const val INCLINATION_CAUTION_ERROR_DEG = 20.0
        const val INCLINATION_JAMMED_EXIT_ERROR_DEG = 18.0
        const val INCLINATION_JAMMED_ERROR_DEG = 25.0
        const val VARIANCE_CAUTION_EXIT_MICRO_TESLA = 3.5
        const val VARIANCE_CAUTION_MICRO_TESLA = 5.0
        const val VARIANCE_JAMMED_EXIT_MICRO_TESLA = 8.5
        const val VARIANCE_JAMMED_MICRO_TESLA = 12.0
        const val BIAS_JUMP_CAUTION_EXIT_MICRO_TESLA = 10.0
        const val BIAS_JUMP_CAUTION_MICRO_TESLA = 15.0
        const val BIAS_JUMP_JAMMED_EXIT_MICRO_TESLA = 22.0
        const val BIAS_JUMP_JAMMED_MICRO_TESLA = 30.0
        const val GYRO_MIN_TURN_DEG = 15.0
        const val GYRO_MAG_CAUTION_MISMATCH_DEG = 20.0
        const val GYRO_MAG_JAMMED_MISMATCH_DEG = 35.0
        const val GYRO_MAG_MISMATCH_TTL_NANOS = 6_000_000_000L
        const val GYRO_MAG_MISMATCH_TTL_SAMPLES = 90
        private const val MIN_HORIZONTAL_FIELD_UT = 2.0
        private const val CAUTION_HORIZONTAL_FIELD_UT = 6.0
        private const val MIN_VECTOR_NORM = 1e-3
    }
}
