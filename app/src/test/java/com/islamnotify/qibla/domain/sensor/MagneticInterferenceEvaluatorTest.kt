package com.islamnotify.qibla.domain.sensor

import com.islamnotify.qibla.domain.model.MagneticHealth
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MagneticInterferenceEvaluatorTest {

    private fun sampleFromMagnitude(
        magnitudeUt: Double,
        inclinationDeg: Double = 0.0,
        biasX: Float = 0f,
        biasY: Float = 0f,
        biasZ: Float = 0f,
        isUncalibrated: Boolean = false,
        timestampNanos: Long = 1_000L,
    ): MagneticSample {
        // Phone flat face-up: +Y = North, +Z = Up.
        // Positive inclination (Northern Hemisphere) points DOWNWARD -> negative Z component.
        val incRad = Math.toRadians(inclinationDeg)
        val bx = 0.0
        val by = magnitudeUt * cos(incRad)
        val bz = -magnitudeUt * sin(incRad)
        return MagneticSample(
            rawX = (bx + biasX).toFloat(),
            rawY = (by + biasY).toFloat(),
            rawZ = (bz + biasZ).toFloat(),
            biasX = biasX,
            biasY = biasY,
            biasZ = biasZ,
            isUncalibrated = isUncalibrated,
            timestampNanos = timestampNanos,
        )
    }

    @Test
    fun `clean Earth field passes in Cairo, South America, and Northern Europe`() {
        val cases = listOf(
            // Cairo ~43 µT, dip +44°
            MagneticExpectation(43.0, 44.0, 4.5),
            // South America (Brazil anomaly) ~25 µT, dip -24°
            MagneticExpectation(25.0, -24.0, -21.0),
            // Northern Europe (Oslo/Stockholm) ~55 µT, dip +72°
            MagneticExpectation(55.0, 72.0, 5.0),
        )
        val flatGravity = floatArrayOf(0f, 0f, 9.81f)

        for (expectation in cases) {
            val evaluator = MagneticInterferenceEvaluator()
            val sample = sampleFromMagnitude(
                magnitudeUt = expectation.expectedMicroTesla,
                inclinationDeg = expectation.expectedInclinationDeg,
            )
            val report = evaluator.evaluate(sample, expectation, flatGravity)
            assertEquals("Expected CLEAN for $expectation, got $report", MagneticHealth.CLEAN, report.health)
            assertEquals(expectation.expectedMicroTesla, report.measuredMicroTesla!!, 0.2)
            assertEquals(0.0, report.inclinationErrorDeg!!, 0.5)
            assertTrue(report.reasons.isEmpty())
        }
    }

    @Test
    fun `magnitude thresholds enforce 15 percent clean, 30 percent caution, above 30 percent jammed`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 40.0, expectedInclinationDeg = 44.0, declinationDeg = 4.5)

        // +14% -> CLEAN (45.6 µT)
        assertEquals(
            MagneticHealth.CLEAN,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(45.6, 44.0), cairo).health,
        )
        // +15% exact -> CLEAN (46.0 µT)
        assertEquals(
            MagneticHealth.CLEAN,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(46.0, 44.0), cairo).health,
        )
        // +18% -> CAUTION (47.2 µT)
        val cautionReport = MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(47.2, 44.0), cairo)
        assertEquals(MagneticHealth.CAUTION, cautionReport.health)
        assertTrue(cautionReport.reasons.any { it.contains("15%") })

        // +25% (<= 30%, no inclination distortion) -> CAUTION (50.0 µT)
        assertEquals(
            MagneticHealth.CAUTION,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(50.0, 44.0), cairo).health,
        )
        // +32% (> 30%) -> JAMMED (52.8 µT)
        val jammedHigh = MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(52.8, 44.0), cairo)
        assertEquals(MagneticHealth.JAMMED, jammedHigh.health)
        assertTrue(jammedHigh.reasons.any { it.contains("30%") })

        // -18% -> CAUTION (32.8 µT)
        assertEquals(
            MagneticHealth.CAUTION,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(32.8, 44.0), cairo).health,
        )
        // -25% (<= 30%, no inclination distortion) -> CAUTION (30.0 µT)
        assertEquals(
            MagneticHealth.CAUTION,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(30.0, 44.0), cairo).health,
        )
        // -32% (> 30%) -> JAMMED (27.2 µT)
        assertEquals(
            MagneticHealth.JAMMED,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(27.2, 44.0), cairo).health,
        )
    }

    @Test
    fun `fallback sanity range 20 to 70 microTesla applies when no location expectation exists`() {
        assertEquals(
            MagneticHealth.CLEAN,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(20.0), null).health,
        )
        assertEquals(
            MagneticHealth.CLEAN,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(70.0), null).health,
        )
        assertEquals(
            MagneticHealth.JAMMED,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(19.0), null).health,
        )
        assertEquals(
            MagneticHealth.JAMMED,
            MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(71.0), null).health,
        )
    }

    @Test
    fun `uncalibrated bias subtraction catches calibrated-looking raw value`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 43.0, expectedInclinationDeg = 44.0, declinationDeg = 4.5)
        val evaluator = MagneticInterferenceEvaluator()

        // Raw looks like a healthy 43 µT, but bias is 30 µT -> corrected |B| = 13 µT -> JAMMED!
        val disguisedSample = MagneticSample(
            rawX = 43f,
            rawY = 0f,
            rawZ = 0f,
            biasX = 30f,
            biasY = 0f,
            biasZ = 0f,
            isUncalibrated = true,
            timestampNanos = 1L,
        )
        val report = evaluator.evaluate(disguisedSample, cairo)
        assertEquals(13.0, report.measuredMicroTesla!!, 1e-4)
        assertEquals(MagneticHealth.JAMMED, report.health)

        // Conversely, huge constant raw (143 µT) with matching bias (100 µT) -> corrected 43 µT -> CLEAN.
        val cleanUncalibrated = MagneticSample(
            rawX = 143f,
            rawY = 0f,
            rawZ = 0f,
            biasX = 100f,
            biasY = 0f,
            biasZ = 0f,
            isUncalibrated = true,
            timestampNanos = 2L,
        )
        val cleanReport = MagneticInterferenceEvaluator().evaluate(cleanUncalibrated, cairo)
        assertEquals(43.0, cleanReport.measuredMicroTesla!!, 1e-4)
        assertEquals(MagneticHealth.CLEAN, cleanReport.health)
    }

    @Test
    fun `hard-iron bias jump escalates to caution above 15 and jammed above 30`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 43.0, expectedInclinationDeg = 44.0, declinationDeg = 4.5)
        val evaluator = MagneticInterferenceEvaluator()

        // Initial baseline bias = (0, 0, 0)
        assertEquals(
            MagneticHealth.CLEAN,
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 0f, isUncalibrated = true), cairo).health,
        )
        // Bias shifts by 12 µT (<= 15) -> CLEAN
        assertEquals(
            MagneticHealth.CLEAN,
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 12f, isUncalibrated = true), cairo).health,
        )
        // Bias shifts by 20 µT (> 15, <= 30) -> CAUTION
        val caution = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 20f, isUncalibrated = true), cairo)
        assertEquals(MagneticHealth.CAUTION, caution.health)
        assertTrue(caution.reasons.any { it.contains("bias jumped", ignoreCase = true) })

        // Bias shifts by 35 µT (> 30) -> JAMMED
        val jammed = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 35f, isUncalibrated = true), cairo)
        assertEquals(MagneticHealth.JAMMED, jammed.health)
        assertTrue(jammed.reasons.any { it.contains("bias jumped", ignoreCase = true) })
    }

    @Test
    fun `soft-iron sliding window swing detects caution above 5 and jammed above 12`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 43.0, expectedInclinationDeg = 44.0, declinationDeg = 4.5)
        val evaluator = MagneticInterferenceEvaluator(windowSize = 5)

        // Small swing: 42..44 µT (swing = 2) -> CLEAN
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sampleFromMagnitude(42.0, 44.0), cairo).health)
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sampleFromMagnitude(44.0, 44.0), cairo).health)

        // Swing > 5 µT while each individual reading stays within ±15% of 43 (36.55..49.45):
        // 40..46 µT (swing = 6 µT) -> CAUTION
        evaluator.reset()
        evaluator.evaluate(sampleFromMagnitude(40.0, 44.0), cairo)
        val caution = evaluator.evaluate(sampleFromMagnitude(46.0, 44.0), cairo)
        assertEquals(MagneticHealth.CAUTION, caution.health)
        assertEquals(6.0, caution.fieldVarianceMicroTesla!!, 0.2)

        // Swing = 11 µT (<= 12 µT) -> still CAUTION
        evaluator.reset()
        evaluator.evaluate(sampleFromMagnitude(37.5, 44.0), cairo)
        val stillCaution = evaluator.evaluate(sampleFromMagnitude(48.5, 44.0), cairo)
        assertEquals(MagneticHealth.CAUTION, stillCaution.health)
        assertEquals(11.0, stillCaution.fieldVarianceMicroTesla!!, 0.2)

        // Swing > 12 µT while each reading stays within ±15% of 43:
        // 36.6..49.2 µT (swing = 12.6 µT) -> JAMMED
        evaluator.reset()
        evaluator.evaluate(sampleFromMagnitude(36.6, 44.0), cairo)
        val jammed = evaluator.evaluate(sampleFromMagnitude(49.2, 44.0), cairo)
        assertEquals(MagneticHealth.JAMMED, jammed.health)
        assertEquals(12.6, jammed.fieldVarianceMicroTesla!!, 0.2)
    }

    @Test
    fun `inclination sign matches Northern positive downward and Southern negative upward`() {
        // Android gravity sensor flat face-up points UP: (0, 0, +9.81).
        val flatGravity = floatArrayOf(0f, 0f, 9.81f)

        // Northern Hemisphere (Cairo): expected +44° (field points DOWN, Bz < 0).
        val northernExp = MagneticExpectation(43.0, 44.0, 4.5)
        val northernTrueSample = MagneticSample(
            rawX = 0f,
            rawY = (43.0 * cos(Math.toRadians(44.0))).toFloat(),
            rawZ = (-43.0 * sin(Math.toRadians(44.0))).toFloat(),
            isUncalibrated = false,
            timestampNanos = 1L,
        )
        val northClean = MagneticInterferenceEvaluator().evaluate(northernTrueSample, northernExp, flatGravity)
        assertEquals(MagneticHealth.CLEAN, northClean.health)
        assertEquals(0.0, northClean.inclinationErrorDeg!!, 0.5)

        // Flip Bz sign to upward (+Bz) with exact normal |B| -> capped at CAUTION (dip error ~88°), never false JAMMED!
        val northernWrongSign = northernTrueSample.copy(rawZ = -northernTrueSample.rawZ)
        val northError = MagneticInterferenceEvaluator().evaluate(northernWrongSign, northernExp, flatGravity)
        assertEquals(MagneticHealth.CAUTION, northError.health)
        assertEquals(88.0, northError.inclinationErrorDeg!!, 1.0)

        // Southern Hemisphere (Sydney): expected -64° (field points UP, Bz > 0).
        val southernExp = MagneticExpectation(57.0, -64.0, 12.5)
        val southernTrueSample = MagneticSample(
            rawX = 0f,
            rawY = (57.0 * cos(Math.toRadians(64.0))).toFloat(),
            rawZ = (57.0 * sin(Math.toRadians(64.0))).toFloat(),
            isUncalibrated = false,
            timestampNanos = 2L,
        )
        val southClean = MagneticInterferenceEvaluator().evaluate(southernTrueSample, southernExp, flatGravity)
        assertEquals(MagneticHealth.CLEAN, southClean.health)
        assertEquals(0.0, southClean.inclinationErrorDeg!!, 0.5)

        // Flip Bz sign to downward (-Bz) with exact normal |B| -> capped at CAUTION (dip error ~128°).
        val southernWrongSign = southernTrueSample.copy(rawZ = -southernTrueSample.rawZ)
        val southError = MagneticInterferenceEvaluator().evaluate(southernWrongSign, southernExp, flatGravity)
        assertEquals(MagneticHealth.CAUTION, southError.health)
        assertEquals(128.0, southError.inclinationErrorDeg!!, 1.0)
    }

    @Test
    fun `corroborated 3D distortion escalates to JAMMED only when both magnitude and inclination degrade`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 44.3, expectedInclinationDeg = 45.4, declinationDeg = 4.5)
        val flatGravity = floatArrayOf(0f, 0f, 9.81f)

        // Galaxy A13 bedroom: |B| = 39.1 µT (11.7% off <= 20%), dip = -1.2° (dip Δ = 46.6° > 25°) -> CAUTION (AMBER)
        val bedroom = MagneticInterferenceEvaluator().evaluate(sampleFromMagnitude(39.1, -1.2), cairo, flatGravity)
        assertEquals(MagneticHealth.CAUTION, bedroom.health)
        assertEquals(46.6, bedroom.inclinationErrorDeg!!, 0.5)

        // Mild magnitude error 18% + large dip Δ 40° -> still CAUTION (magnitude <= 20%)
        val mildMagLargeDip = MagneticInterferenceEvaluator().evaluate(
            sampleFromMagnitude(44.3 * 0.82, 5.4),
            cairo,
            flatGravity,
        )
        assertEquals(MagneticHealth.CAUTION, mildMagLargeDip.health)

        // Moderate magnitude error 22% + moderate dip Δ 20° -> still CAUTION (dip <= 25°)
        val modMagModDip = MagneticInterferenceEvaluator().evaluate(
            sampleFromMagnitude(44.3 * 0.78, 25.4),
            cairo,
            flatGravity,
        )
        assertEquals(MagneticHealth.CAUTION, modMagModDip.health)

        // Corroborated 3D distortion: magnitude 22% off (> 20%) AND dip Δ 30° (> 25°) -> JAMMED (RED)!
        val evaluator = MagneticInterferenceEvaluator(windowSize = 2)
        val corroborated = evaluator.evaluate(sampleFromMagnitude(44.3 * 0.78, 15.4), cairo, flatGravity)
        assertEquals(MagneticHealth.JAMMED, corroborated.health)
        assertTrue(corroborated.reasons.any { it.contains("3D field distortion") })

        // Deadband hold: magnitude 18% (>= 16%) AND dip Δ 20° (>= 18°) -> holds JAMMED
        assertEquals(
            MagneticHealth.JAMMED,
            evaluator.evaluate(sampleFromMagnitude(44.3 * 0.82, 25.4), cairo, flatGravity).health,
        )
        // Exit when dip drops below 18° (dip Δ = 16°): magnitude is 18% (> 15%) -> steps to CAUTION
        assertEquals(
            MagneticHealth.CAUTION,
            evaluator.evaluate(sampleFromMagnitude(44.3 * 0.82, 29.4), cairo, flatGravity).health,
        )
    }

    @Test
    fun `gyro vs mag mismatch ignores small turns and escalates large mismatches`() {
        val cairo = MagneticExpectation(43.0, 44.0, 4.5)
        val evaluator = MagneticInterferenceEvaluator()

        // Turn < 15° ignored even if mag disagrees completely.
        evaluator.recordTurnComparison(gyroDeltaDeg = 10.0, magDeltaDeg = -40.0)
        val ignored = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo)
        assertEquals(MagneticHealth.CLEAN, ignored.health)
        assertNull(ignored.gyroMagMismatchDeg)

        // Turn >= 15°, mismatch = 25° -> CAUTION.
        evaluator.recordTurnComparison(gyroDeltaDeg = 30.0, magDeltaDeg = 5.0)
        val caution = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo)
        assertEquals(MagneticHealth.CAUTION, caution.health)
        assertEquals(25.0, caution.gyroMagMismatchDeg!!, 1e-6)

        // Turn >= 15°, mismatch = 40° across wrap-around (gyro +20°, mag -20°) -> JAMMED.
        evaluator.recordTurnComparison(gyroDeltaDeg = 20.0, magDeltaDeg = -20.0)
        val jammed = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo)
        assertEquals(MagneticHealth.JAMMED, jammed.health)
        assertEquals(40.0, jammed.gyroMagMismatchDeg!!, 1e-6)

        // Matching large turn clears mismatch back to CLEAN.
        evaluator.recordTurnComparison(gyroDeltaDeg = 45.0, magDeltaDeg = 42.0)
        val recovered = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo)
        assertEquals(MagneticHealth.CLEAN, recovered.health)
        assertEquals(3.0, recovered.gyroMagMismatchDeg!!, 1e-6)
    }

    @Test
    fun `reset clears window variance, bias baseline, and gyro-mag mismatch`() {
        val cairo = MagneticExpectation(43.0, 44.0, 4.5)
        val evaluator = MagneticInterferenceEvaluator()

        evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 0f, isUncalibrated = true), cairo)
        evaluator.evaluate(sampleFromMagnitude(55.0, 44.0, biasX = 40f, isUncalibrated = true), cairo)
        evaluator.recordTurnComparison(gyroDeltaDeg = 45.0, magDeltaDeg = 0.0)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo).health)

        evaluator.reset()

        val afterReset = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 40f, isUncalibrated = true), cairo)
        assertEquals(MagneticHealth.CLEAN, afterReset.health)
        assertNull(afterReset.fieldVarianceMicroTesla)
        assertNull(afterReset.gyroMagMismatchDeg)
        assertNotNull(afterReset.measuredMicroTesla)
    }

    @Test
    fun `rolling bias window recovers to CLEAN after HAL convergence or removing magnetic case`() {
        val cairo = MagneticExpectation(43.0, 44.0, 4.5)
        val evaluator = MagneticInterferenceEvaluator(windowSize = 5)

        // Start at clean (0, 0, 0) bias
        assertEquals(
            MagneticHealth.CLEAN,
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 0f, isUncalibrated = true), cairo).health,
        )
        // Magnetic case attached: sudden bias jump to 35 µT -> JAMMED
        assertEquals(
            MagneticHealth.JAMMED,
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 35f, isUncalibrated = true), cairo).health,
        )
        // Case removed: steady clean (0, 0, 0) samples decay old jammed entries out of the window
        repeat(5) {
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 0f, isUncalibrated = true), cairo)
        }
        assertEquals(
            MagneticHealth.CLEAN,
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 0f, isUncalibrated = true), cairo).health,
        )

        // HAL converges from (0, 0, 0) to steady factory bias (40, 0, 0) -> recovers to CLEAN
        repeat(5) {
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 40f, isUncalibrated = true), cairo)
        }
        assertEquals(
            MagneticHealth.CLEAN,
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 40f, isUncalibrated = true), cairo).health,
        )
    }

    @Test
    fun `gyro mag mismatch expires after 6 second TTL or sample count fallback`() {
        val cairo = MagneticExpectation(43.0, 44.0, 4.5)
        val evaluator = MagneticInterferenceEvaluator()

        // Monotonic timestamp TTL (6s)
        val t0 = 1_000_000_000L
        evaluator.recordTurnComparison(gyroDeltaDeg = 45.0, magDeltaDeg = 0.0, timestampNanos = t0)
        assertEquals(
            MagneticHealth.JAMMED,
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, timestampNanos = t0 + 1_000_000_000L), cairo).health,
        )
        val expiredByTime = evaluator.evaluate(
            sampleFromMagnitude(43.0, 44.0, timestampNanos = t0 + MagneticInterferenceEvaluator.GYRO_MAG_MISMATCH_TTL_NANOS),
            cairo,
        )
        assertEquals(MagneticHealth.CLEAN, expiredByTime.health)
        assertNull(expiredByTime.gyroMagMismatchDeg)

        // Fallback sample-count TTL when no timestamp is supplied
        evaluator.recordTurnComparison(gyroDeltaDeg = 45.0, magDeltaDeg = 0.0)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo).health)
        repeat(MagneticInterferenceEvaluator.GYRO_MAG_MISMATCH_TTL_SAMPLES) {
            evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo)
        }
        val expiredBySamples = evaluator.evaluate(sampleFromMagnitude(43.0, 44.0), cairo)
        assertEquals(MagneticHealth.CLEAN, expiredBySamples.health)
        assertNull(expiredBySamples.gyroMagMismatchDeg)
    }

    @Test
    fun `schmitt trigger deadbands prevent boundary chatter on magnitude and inclination`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 40.0, expectedInclinationDeg = 44.0, declinationDeg = 4.5)
        val flatGravity = floatArrayOf(0f, 0f, 9.81f)
        val evaluator = MagneticInterferenceEvaluator(windowSize = 2)

        // Magnitude: enter CAUTION > 15% (46.4 µT = +16%), hold at +13% (45.2 µT), exit < 12% (44.4 µT = +11%)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(46.4, 44.0), cairo).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(45.2, 44.0), cairo).health)
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sampleFromMagnitude(44.4, 44.0), cairo).health)

        // Magnitude: enter JAMMED > 30% (52.4 µT = +31%), hold at +26% (50.4 µT), step to CAUTION at +22% (48.8 µT)
        evaluator.reset()
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(52.4, 44.0), cairo).health)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(50.4, 44.0), cairo).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(48.8, 44.0), cairo).health)

        // Inclination alone: enter CAUTION > 20° (error 22°), hold at error 16°, exit < 14° (error 12°)
        evaluator.reset()
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(40.0, 66.0), cairo, flatGravity).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(40.0, 60.0), cairo, flatGravity).health)
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sampleFromMagnitude(40.0, 56.0), cairo, flatGravity).health)

        // Inclination alone > 25° (error 35°) stays capped at CAUTION when |B| is normal
        evaluator.reset()
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(40.0, 79.0), cairo, flatGravity).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(40.0, 62.0), cairo, flatGravity).health)
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sampleFromMagnitude(40.0, 56.0), cairo, flatGravity).health)
    }

    @Test
    fun `schmitt trigger deadbands prevent boundary chatter on soft-iron variance and hard-iron bias`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 43.0, expectedInclinationDeg = 44.0, declinationDeg = 4.5)
        val evaluator = MagneticInterferenceEvaluator(windowSize = 2)

        // Variance: enter CAUTION > 5.0 µT (swing 6.0), hold at 4.0 µT (>= 3.5), exit < 3.5 µT (swing 3.0)
        evaluator.evaluate(sampleFromMagnitude(40.0, 44.0), cairo)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(46.0, 44.0), cairo).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(42.0, 44.0), cairo).health)
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sampleFromMagnitude(45.0, 44.0), cairo).health)

        // Variance: enter JAMMED > 12.0 µT (swing 12.6), hold at 9.0 µT (>= 8.5), step to CAUTION at 7.0 µT (< 8.5)
        evaluator.reset()
        evaluator.evaluate(sampleFromMagnitude(36.6, 44.0), cairo)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(49.2, 44.0), cairo).health)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(40.2, 44.0), cairo).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(47.2, 44.0), cairo).health)

        // Hard-iron bias: enter CAUTION > 15.0 µT (delta 18), hold at 12.0 µT (>= 10), exit < 10.0 µT (delta 4)
        evaluator.reset()
        evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 0f, isUncalibrated = true), cairo)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 18f, isUncalibrated = true), cairo).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 12f, isUncalibrated = true), cairo).health)
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 14f, isUncalibrated = true), cairo).health)

        // Hard-iron bias: enter JAMMED > 30.0 µT (delta 32), hold at 25.0 µT (>= 22), step to CAUTION at 12.0 µT (< 22, >= 10)
        evaluator.reset()
        evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 0f, isUncalibrated = true), cairo)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 32f, isUncalibrated = true), cairo).health)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 25f, isUncalibrated = true), cairo).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sampleFromMagnitude(43.0, 44.0, biasX = 20f, isUncalibrated = true), cairo).health)
    }

    @Test
    fun `includeReasons false preserves health metrics while skipping reason strings`() {
        val cairo = MagneticExpectation(expectedMicroTesla = 40.0, expectedInclinationDeg = 44.0, declinationDeg = 4.5)
        val flatGravity = floatArrayOf(0f, 0f, 9.81f)
        val evaluator = MagneticInterferenceEvaluator(includeReasons = false)

        val caution = evaluator.evaluate(sampleFromMagnitude(47.2, 44.0), cairo, flatGravity)
        assertEquals(MagneticHealth.CAUTION, caution.health)
        assertEquals(47.2, caution.measuredMicroTesla!!, 0.1)
        assertTrue(caution.reasons.isEmpty())

        val jammed = evaluator.evaluate(sampleFromMagnitude(60.0, 10.0), cairo, flatGravity)
        assertEquals(MagneticHealth.JAMMED, jammed.health)
        assertEquals(60.0, jammed.measuredMicroTesla!!, 0.1)
        assertNotNull(jammed.inclinationErrorDeg)
        assertTrue(jammed.reasons.isEmpty())

        val unavailable = evaluator.evaluate(
            MagneticSample(Float.NaN, 0f, 0f, isUncalibrated = false, timestampNanos = 1L),
            cairo,
        )
        assertEquals(MagneticHealth.UNAVAILABLE, unavailable.health)
        assertTrue(unavailable.reasons.isEmpty())
    }
}
