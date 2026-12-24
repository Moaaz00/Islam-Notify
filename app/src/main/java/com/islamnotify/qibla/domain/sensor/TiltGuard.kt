package com.islamnotify.qibla.domain.sensor

import kotlin.math.abs

/**
 * Checks whether the device is tilted too steeply for reliable horizontal compass readings.
 */
object TiltGuard {
    const val DEFAULT_THRESHOLD_DEG = 55.0
    const val ENTER_THRESHOLD_DEG = 58.0
    const val EXIT_THRESHOLD_DEG = 48.0

    /** Tests the total tilt of the screen, including compound pitch/roll and face-down use. */
    fun isTooTiltedFromScreenNormal(upComponent: Double, wasTilted: Boolean): Boolean {
        if (!upComponent.isFinite()) return true
        return if (wasTilted) {
            upComponent <= kotlin.math.cos(Math.toRadians(EXIT_THRESHOLD_DEG))
        } else {
            upComponent < kotlin.math.cos(Math.toRadians(ENTER_THRESHOLD_DEG))
        }
    }

    /**
     * Returns `true` when either `abs(pitchDeg)` or `abs(rollDeg)` strictly exceeds [thresholdDeg].
     */
    fun isTooTilted(
        pitchDeg: Double,
        rollDeg: Double,
        thresholdDeg: Double = DEFAULT_THRESHOLD_DEG,
    ): Boolean {
        if (!pitchDeg.isFinite() || !rollDeg.isFinite() || !thresholdDeg.isFinite()) {
            return false
        }
        return abs(pitchDeg) > thresholdDeg || abs(rollDeg) > thresholdDeg
    }

    /**
     * Hysteresis tilt check: enters `true` only when `max(|pitch|, |roll|) > [enterThresholdDeg]`
     * and exits back to `false` only when `max(|pitch|, |roll|) < [exitThresholdDeg]`.
     */
    fun isTooTilted(
        pitchDeg: Double,
        rollDeg: Double,
        wasTilted: Boolean,
        enterThresholdDeg: Double = ENTER_THRESHOLD_DEG,
        exitThresholdDeg: Double = EXIT_THRESHOLD_DEG,
    ): Boolean {
        if (!pitchDeg.isFinite() || !rollDeg.isFinite() || !enterThresholdDeg.isFinite() || !exitThresholdDeg.isFinite()) {
            return false
        }
        val maxAbs = maxOf(abs(pitchDeg), abs(rollDeg))
        return if (wasTilted) maxAbs >= exitThresholdDeg else maxAbs > enterThresholdDeg
    }
}
