package com.islamnotify.qibla.domain.sensor

import kotlin.math.abs

/**
 * Checks whether the device is tilted too steeply for reliable horizontal compass readings.
 */
object TiltGuard {
    const val DEFAULT_THRESHOLD_DEG = 55.0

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
}
