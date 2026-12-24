package com.islamnotify.qibla.domain.sensor

import com.islamnotify.qibla.domain.model.MagneticHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BasicCompassPhysicsTest {
    private fun sample(time: Long) = MagneticSample(0f, 40f, 0f, isUncalibrated = false, timestampNanos = time)

    @Test
    fun `frozen magnetometer becomes jammed during a gradual gyro turn`() {
        val evaluator = MagneticInterferenceEvaluator()
        val comparison = MagneticTurnComparison(evaluator)

        repeat(41) { index ->
            comparison.add(350.0 + index, 350.0, index * 20_000_000L + 1)
        }
        val report = evaluator.evaluate(sample(900_000_000L))
        assertEquals(MagneticHealth.JAMMED, report.health)
        assertEquals(40.0, report.gyroMagMismatchDeg!!, 1e-9)
    }

    @Test
    fun `matching gyro and magnetic turns stay clean across north`() {
        val evaluator = MagneticInterferenceEvaluator()
        val comparison = MagneticTurnComparison(evaluator)
        repeat(51) { index ->
            comparison.add((350.0 + index) % 360.0, (340.0 + index) % 360.0, index * 20_000_000L + 1)
        }
        val report = evaluator.evaluate(sample(1_100_000_000L))
        assertEquals(MagneticHealth.CLEAN, report.health)
        assertEquals(0.0, report.gyroMagMismatchDeg!!, 1e-9)
    }

    @Test
    fun `horizontal field below NOAA thresholds warns even when total intensity is normal`() {
        for ((horizontal, expectedHealth) in listOf(
            1.9 to MagneticHealth.JAMMED,
            2.0 to MagneticHealth.CAUTION,
            6.0 to MagneticHealth.CLEAN,
        )) {
            val report = MagneticInterferenceEvaluator().evaluate(
                sample(1L),
                MagneticExpectation(40.0, 0.0, 0.0, horizontalMicroTesla = horizontal),
            )
            assertEquals(expectedHealth, report.health)
        }
    }

    @Test
    fun `normal field magnitude cannot hide a fused heading that disagrees with direct heading`() {
        val evaluator = MagneticInterferenceEvaluator()
        assertEquals(MagneticHealth.CLEAN, evaluator.evaluate(sample(1), vectorHeadingDeltaDeg = 3.0).health)
        assertEquals(MagneticHealth.CAUTION, evaluator.evaluate(sample(2), vectorHeadingDeltaDeg = -30.0).health)
        assertEquals(MagneticHealth.JAMMED, evaluator.evaluate(sample(3), vectorHeadingDeltaDeg = 50.0).health)
    }

    @Test
    fun `a nearly vertical measured field cannot support a compass heading`() {
        val evaluator = MagneticInterferenceEvaluator()
        val report = evaluator.evaluate(
            MagneticSample(0f, 1f, -40f, isUncalibrated = false, timestampNanos = 1),
            MagneticExpectation(40.0, 45.0, 0.0, horizontalMicroTesla = 28.0),
            floatArrayOf(0f, 0f, 9.81f),
        )
        assertEquals(MagneticHealth.JAMMED, report.health)
    }

    @Test
    fun `screen normal catches compound tilt and face down with a stable recovery band`() {
        val compoundUpComponent = kotlin.math.cos(Math.toRadians(46.0)) *
            kotlin.math.cos(Math.toRadians(46.0))
        assertTrue(TiltGuard.isTooTiltedFromScreenNormal(compoundUpComponent, wasTilted = false))
        assertTrue(TiltGuard.isTooTiltedFromScreenNormal(-1.0, wasTilted = false))
        val at52Degrees = kotlin.math.cos(Math.toRadians(52.0))
        assertTrue(TiltGuard.isTooTiltedFromScreenNormal(at52Degrees, wasTilted = true))
        assertFalse(TiltGuard.isTooTiltedFromScreenNormal(at52Degrees, wasTilted = false))
        assertFalse(TiltGuard.isTooTiltedFromScreenNormal(1.0, wasTilted = true))
    }
}
