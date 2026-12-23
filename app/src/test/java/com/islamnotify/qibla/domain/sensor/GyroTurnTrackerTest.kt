package com.islamnotify.qibla.domain.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GyroTurnTrackerTest {

    @Test
    fun `returns null before anchoring and after reset`() {
        val tracker = GyroTurnTracker()
        assertFalse(tracker.isAnchored)
        assertNull(tracker.currentHeadingDeg(45.0))

        tracker.anchor(currentGameRotationAzimuthDeg = 10.0, knownTrueNorthHeadingDeg = 90.0)
        assertTrue(tracker.isAnchored)
        assertEquals(90.0, tracker.currentHeadingDeg(10.0)!!, 1e-9)

        tracker.reset()
        assertFalse(tracker.isAnchored)
        assertNull(tracker.currentHeadingDeg(10.0))
    }

    @Test
    fun `tracks clockwise and counter-clockwise turns across 0 and 360 wrap-around`() {
        val tracker = GyroTurnTracker()
        tracker.anchor(currentGameRotationAzimuthDeg = 350.0, knownTrueNorthHeadingDeg = 10.0)

        // Turn clockwise 20° (350 -> 10 on gyro) => 10 + 20 = 30° True North.
        assertEquals(30.0, tracker.currentHeadingDeg(10.0)!!, 1e-9)

        // Turn counter-clockwise 30° from anchor (350 -> 320 on gyro) => 10 - 30 = 340° True North.
        assertEquals(340.0, tracker.currentHeadingDeg(320.0)!!, 1e-9)

        // Turn clockwise 190° from anchor (350 -> 180 on gyro) => 10 + 190 = 200° True North.
        assertEquals(200.0, tracker.currentHeadingDeg(180.0)!!, 1e-9)
    }

    @Test
    fun `ignores non-finite inputs`() {
        val tracker = GyroTurnTracker()
        tracker.anchor(Double.NaN, 100.0)
        assertFalse(tracker.isAnchored)

        tracker.anchor(45.0, 120.0)
        assertNull(tracker.currentHeadingDeg(Double.POSITIVE_INFINITY))
        assertEquals(120.0, tracker.currentHeadingDeg(45.0)!!, 1e-9)
    }
}
