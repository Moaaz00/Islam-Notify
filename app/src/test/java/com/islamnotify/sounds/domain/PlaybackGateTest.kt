package com.islamnotify.sounds.domain

import com.islamnotify.sounds.domain.PlaybackGate.Decision.GIVE_UP
import com.islamnotify.sounds.domain.PlaybackGate.Decision.PLAY
import com.islamnotify.sounds.domain.PlaybackGate.Decision.WAIT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackGateTest {

    private val start = 1_000_000L
    private val late = PlaybackGate.LATE_START_LIMIT_MS
    private val resume = PlaybackGate.RESUME_LIMIT_MS

    @Test
    fun `plays at once when nothing blocks it`() {
        val gate = PlaybackGate(start)
        assertEquals(PLAY, gate.decide(blocked = false, nowMs = start))
        assertTrue(gate.hasStarted)
    }

    @Test
    fun `waits while blocked, then starts late within the limit`() {
        val gate = PlaybackGate(start)
        assertEquals(WAIT, gate.decide(blocked = true, nowMs = start))
        assertEquals(WAIT, gate.decide(blocked = true, nowMs = start + late - 1))
        assertFalse(gate.hasStarted)
        assertEquals(PLAY, gate.decide(blocked = false, nowMs = start + late))
    }

    @Test
    fun `gives up when it could only start too late`() {
        val gate = PlaybackGate(start)
        assertEquals(WAIT, gate.decide(blocked = true, nowMs = start))
        assertEquals(GIVE_UP, gate.decide(blocked = true, nowMs = start + late + 1))
    }

    @Test
    fun `gives up when the block clears after the start limit`() {
        // E.g. the phone was asleep and the next check comes late: never start a stale azan.
        val gate = PlaybackGate(start)
        assertEquals(GIVE_UP, gate.decide(blocked = false, nowMs = start + late + 1))
    }

    @Test
    fun `resumes after a short interruption`() {
        val gate = PlaybackGate(start)
        gate.decide(blocked = false, nowMs = start)
        assertEquals(WAIT, gate.decide(blocked = true, nowMs = start + 10_000))
        assertEquals(WAIT, gate.decide(blocked = true, nowMs = start + 10_000 + resume))
        assertEquals(PLAY, gate.decide(blocked = false, nowMs = start + 10_000 + resume))
    }

    @Test
    fun `gives up after a long interruption`() {
        val gate = PlaybackGate(start)
        gate.decide(blocked = false, nowMs = start)
        assertEquals(WAIT, gate.decide(blocked = true, nowMs = start + 10_000))
        assertEquals(GIVE_UP, gate.decide(blocked = true, nowMs = start + 10_000 + resume + 1))
    }

    @Test
    fun `gives up when a long interruption ends between two checks`() {
        val gate = PlaybackGate(start)
        gate.decide(blocked = false, nowMs = start)
        gate.decide(blocked = true, nowMs = start + 10_000)
        assertEquals(GIVE_UP, gate.decide(blocked = false, nowMs = start + 10_000 + resume + 1))
    }

    @Test
    fun `each interruption gets its own resume limit`() {
        val gate = PlaybackGate(start)
        gate.decide(blocked = false, nowMs = start)
        gate.decide(blocked = true, nowMs = start + 1_000)
        assertEquals(PLAY, gate.decide(blocked = false, nowMs = start + 1_000 + resume - 1))
        // Second interruption much later: measured from its own beginning.
        val second = start + 10 * resume
        assertEquals(WAIT, gate.decide(blocked = true, nowMs = second))
        assertEquals(PLAY, gate.decide(blocked = false, nowMs = second + resume - 1))
    }

    @Test
    fun `the start limit no longer applies once started`() {
        val gate = PlaybackGate(start)
        gate.decide(blocked = false, nowMs = start)
        assertEquals(PLAY, gate.decide(blocked = false, nowMs = start + 3 * late))
    }
}
