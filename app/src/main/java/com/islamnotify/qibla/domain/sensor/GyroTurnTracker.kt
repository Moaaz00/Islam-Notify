package com.islamnotify.qibla.domain.sensor

import com.islamnotify.qibla.domain.math.AngleMath

/**
 * Pure-gyro heading tracker for the optional "Guide me to turn" ring.
 *
 * Anchors a magnetometer-free game-rotation-vector azimuth to a known True North heading
 * (e.g., manually aligned by the user on a map or shadow) and tracks subsequent relative turns
 * cleanly across `0°/360°` wrap-around.
 */
class GyroTurnTracker {
    private var anchorGyroAzimuthDeg: Double? = null
    private var anchorTrueNorthHeadingDeg: Double? = null

    /** `true` once [anchor] has been called with finite angles. */
    val isAnchored: Boolean
        get() = anchorGyroAzimuthDeg != null && anchorTrueNorthHeadingDeg != null

    /**
     * Anchors [currentGameRotationAzimuthDeg] to [knownTrueNorthHeadingDeg].
     */
    fun anchor(
        currentGameRotationAzimuthDeg: Double,
        knownTrueNorthHeadingDeg: Double,
    ) {
        if (!currentGameRotationAzimuthDeg.isFinite() || !knownTrueNorthHeadingDeg.isFinite()) {
            return
        }
        anchorGyroAzimuthDeg = AngleMath.normalizeDegrees(currentGameRotationAzimuthDeg)
        anchorTrueNorthHeadingDeg = AngleMath.normalizeDegrees(knownTrueNorthHeadingDeg)
    }

    /**
     * Returns the tracked True North heading in `[0.0, 360.0)` for [gameRotationAzimuthDeg],
     * or `null` when not anchored or given a non-finite reading.
     */
    fun currentHeadingDeg(gameRotationAzimuthDeg: Double): Double? {
        val anchorGyro = anchorGyroAzimuthDeg ?: return null
        val anchorTrue = anchorTrueNorthHeadingDeg ?: return null
        if (!gameRotationAzimuthDeg.isFinite()) return null
        val delta = AngleMath.shortestAngleDelta(anchorGyro, gameRotationAzimuthDeg)
        return AngleMath.normalizeDegrees(anchorTrue + delta)
    }

    /** Clears the current anchor state. */
    fun reset() {
        anchorGyroAzimuthDeg = null
        anchorTrueNorthHeadingDeg = null
    }
}
