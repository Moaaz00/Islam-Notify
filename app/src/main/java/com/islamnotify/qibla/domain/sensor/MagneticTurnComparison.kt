package com.islamnotify.qibla.domain.sensor

import com.islamnotify.qibla.domain.math.AngleMath
import kotlin.math.abs

/** Compares both sensors over the same turn without re-anchoring every 15 degrees. */
internal class MagneticTurnComparison(private val evaluator: MagneticInterferenceEvaluator) {
    private data class Anchor(val gyro: Double, val magnetic: Double, val timeNanos: Long)

    private var anchor: Anchor? = null
    private var previousTurn = 0.0

    fun add(gyro: Double, magnetic: Double, timeNanos: Long) {
        val start = anchor
        if (start == null || timeNanos - start.timeNanos !in 0..MAX_INTERVAL_NANOS) {
            reset()
            anchor = Anchor(gyro, magnetic, timeNanos)
            return
        }

        val turn = AngleMath.shortestAngleDelta(start.gyro, gyro)
        if (abs(turn) >= MagneticInterferenceEvaluator.GYRO_MIN_TURN_DEG &&
            abs(turn) >= abs(previousTurn)
        ) {
            evaluator.recordTurnComparison(
                turn, AngleMath.shortestAngleDelta(start.magnetic, magnetic), timeNanos,
            )
            previousTurn = turn
        }
        if (abs(turn) >= REANCHOR_DEG || abs(previousTurn) - abs(turn) >= REVERSAL_DEG) {
            reset()
            anchor = Anchor(gyro, magnetic, timeNanos)
        }
    }

    fun reset() {
        anchor = null
        previousTurn = 0.0
    }

    private companion object {
        const val MAX_INTERVAL_NANOS = 3_000_000_000L
        const val REANCHOR_DEG = 60.0
        const val REVERSAL_DEG = 10.0
    }
}
