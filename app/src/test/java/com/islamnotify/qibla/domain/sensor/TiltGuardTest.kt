package com.islamnotify.qibla.domain.sensor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TiltGuardTest {

    @Test
    fun `flat and borderline 55 degree angles are allowed`() {
        assertFalse(TiltGuard.isTooTilted(0.0, 0.0))
        assertFalse(TiltGuard.isTooTilted(55.0, 0.0))
        assertFalse(TiltGuard.isTooTilted(-55.0, 0.0))
        assertFalse(TiltGuard.isTooTilted(0.0, 55.0))
        assertFalse(TiltGuard.isTooTilted(0.0, -55.0))
        assertFalse(TiltGuard.isTooTilted(55.0, -55.0))
    }

    @Test
    fun `steep pitch or roll beyond threshold is flagged`() {
        assertTrue(TiltGuard.isTooTilted(55.1, 0.0))
        assertTrue(TiltGuard.isTooTilted(-55.1, 0.0))
        assertTrue(TiltGuard.isTooTilted(0.0, 55.1))
        assertTrue(TiltGuard.isTooTilted(0.0, -55.1))
        assertTrue(TiltGuard.isTooTilted(30.0, 45.0, thresholdDeg = 40.0))
    }

    @Test
    fun `non-finite inputs return false`() {
        assertFalse(TiltGuard.isTooTilted(Double.NaN, 0.0))
        assertFalse(TiltGuard.isTooTilted(0.0, Double.POSITIVE_INFINITY))
        assertFalse(TiltGuard.isTooTilted(60.0, 0.0, thresholdDeg = Double.NaN))
        assertFalse(TiltGuard.isTooTilted(Double.NaN, 0.0, wasTilted = true))
    }

    @Test
    fun `hysteresis enters above 58 deg, holds in 48 to 58 band, exits below 48 deg`() {
        assertFalse(TiltGuard.isTooTilted(58.0, 0.0, wasTilted = false))
        assertTrue(TiltGuard.isTooTilted(58.1, 0.0, wasTilted = false))
        assertTrue(TiltGuard.isTooTilted(0.0, -58.5, wasTilted = false))

        assertTrue(TiltGuard.isTooTilted(54.0, 0.0, wasTilted = true))
        assertTrue(TiltGuard.isTooTilted(48.0, 0.0, wasTilted = true))
        assertFalse(TiltGuard.isTooTilted(47.9, 0.0, wasTilted = true))
        assertFalse(TiltGuard.isTooTilted(0.0, -47.9, wasTilted = true))
    }
}
