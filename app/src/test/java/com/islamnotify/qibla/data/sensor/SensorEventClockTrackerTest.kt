package com.islamnotify.qibla.data.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SensorEventClockTrackerTest {

    private companion object {
        const val MS = 1_000_000L
        const val SEC = 1_000_000_000L
    }

    @Test
    fun `normal CLOCK_BOOTTIME events within 0 to 1s age are accepted`() {
        val tracker = SensorEventClockTracker()
        val now = 100 * SEC

        assertEquals(now, tracker.freshnessNanos(now, now))
        assertEquals(now - 250 * MS, tracker.freshnessNanos(now - 250 * MS, now))
        assertEquals(now - SEC, tracker.freshnessNanos(now - SEC, now))
    }

    @Test
    fun `small negative DSP skew is accepted while large negative skew is rejected on single sample`() {
        val tracker = SensorEventClockTracker()
        val now = 100 * SEC

        assertEquals(now + 25 * MS, tracker.freshnessNanos(now + 25 * MS, now))
        assertEquals(now + 50 * MS, tracker.freshnessNanos(now + 50 * MS, now))
        assertNull(tracker.freshnessNanos(now + 200 * MS, now))
    }

    @Test
    fun `stale single-shot event and non-positive timestamps are rejected`() {
        val tracker = SensorEventClockTracker()
        val now = 100 * SEC

        assertNull(tracker.freshnessNanos(0L, now))
        assertNull(tracker.freshnessNanos(-10 * MS, now))
        assertNull(tracker.freshnessNanos(now - 5 * SEC, now))
    }

    @Test
    fun `OEM CLOCK_MONOTONIC mismatch latches onto receipt time after consecutive advancing events`() {
        val tracker = SensorEventClockTracker(mismatchSamplesToLatch = 2)
        val now0 = 1_000 * SEC
        val monotonicStart = 400 * SEC // 600s behind elapsedRealtimeNanos after deep sleep

        // Sample 0 seeds the out-of-range baseline (1st consecutive mismatch, dropped).
        assertNull(tracker.freshnessNanos(monotonicStart, now0))

        // Sample 1 (+20ms): 2nd consecutive advancing mismatch -> latches and returns receipt time!
        val now1 = now0 + 20 * MS
        assertEquals(now1, tracker.freshnessNanos(monotonicStart + 20 * MS, now1))

        // Subsequent live monotonic events continue to be accepted with receipt-time freshness.
        val now2 = now0 + 40 * MS
        assertEquals(now2, tracker.freshnessNanos(monotonicStart + 40 * MS, now2))

        // Returning to normal CLOCK_BOOTTIME unlatches cleanly.
        val now3 = now0 + 60 * MS
        val normalTs = now3 - 10 * MS
        assertEquals(normalTs, tracker.freshnessNanos(normalTs, now3))

        // After reset, mismatch must re-earn latch from scratch.
        tracker.reset()
        assertNull(tracker.freshnessNanos(monotonicStart + 100 * MS, now3 + 20 * MS))
        assertEquals(
            now3 + 40 * MS,
            tracker.freshnessNanos(monotonicStart + 120 * MS, now3 + 40 * MS),
        )
    }

    @Test
    fun `non-advancing out-of-range timestamps do not latch`() {
        val tracker = SensorEventClockTracker(mismatchSamplesToLatch = 2)
        val now = 1_000 * SEC
        val frozenStale = 400 * SEC

        assertNull(tracker.freshnessNanos(frozenStale, now))
        assertNull(tracker.freshnessNanos(frozenStale, now + 20 * MS))
        assertNull(tracker.freshnessNanos(frozenStale, now + 40 * MS))
        assertNull(tracker.freshnessNanos(frozenStale - 5 * MS, now + 60 * MS))
    }

    @Test
    fun `switching from CLOCK_BOOTTIME provider to CLOCK_MONOTONIC provider keeps monotonic freshness timestamps`() {
        val provider0 = SensorEventClockTracker(mismatchSamplesToLatch = 2)
        val now0 = 1_000 * SEC
        val ts0 = provider0.freshnessNanos(now0 - 5 * MS, now0)
        assertEquals(now0 - 5 * MS, ts0)

        // Fallback provider starts fresh (new tracker + reset lastEmittedNanos = 0L) on CLOCK_MONOTONIC (400s).
        val provider1 = SensorEventClockTracker(mismatchSamplesToLatch = 2)
        var lastEmittedNanos = 0L
        val monoStart = 400 * SEC

        val now1 = now0 + 1_100 * MS
        assertNull(provider1.freshnessNanos(monoStart, now1))

        val now2 = now1 + 20 * MS
        val latched1 = provider1.freshnessNanos(monoStart + 20 * MS, now2)
        assertEquals(now2, latched1)
        assert(latched1!! > lastEmittedNanos)
        lastEmittedNanos = latched1

        val now3 = now2 + 20 * MS
        val latched2 = provider1.freshnessNanos(monoStart + 40 * MS, now3)
        assertEquals(now3, latched2)
        assert(latched2!! > lastEmittedNanos)
    }
}
