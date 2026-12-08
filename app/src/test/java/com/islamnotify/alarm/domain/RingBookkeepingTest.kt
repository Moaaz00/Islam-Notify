package com.islamnotify.alarm.domain

import com.islamnotify.alarm.domain.RingBookkeeping.Check
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class RingBookkeepingTest {

    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val repeating = PrayerAlarm(id = 1, kind = AlarmKind.FIXED, repeatDays = setOf(DayOfWeek.MONDAY))
    private val once = PrayerAlarm(id = 2, kind = AlarmKind.FIXED)

    private fun proceed(check: Check) = check as Check.Proceed

    @Test
    fun `nothing owed - proceed unchanged`() {
        val alarm = repeating.copy(nextRingAt = now + 60 * minute)
        val c = proceed(RingBookkeeping.check(alarm, now))
        assertEquals(alarm, c.alarm)
        assertNull(c.missedAt)
    }

    @Test
    fun `ring due a moment ago may be in flight - left alone`() {
        assertTrue(RingBookkeeping.check(repeating.copy(nextRingAt = now - 30_000), now) is Check.InFlight)
        assertTrue(RingBookkeeping.check(repeating.copy(snoozedUntil = now - 30_000), now) is Check.InFlight)
    }

    @Test
    fun `after boot nothing is in flight - an overdue ring is missed`() {
        val c = proceed(RingBookkeeping.check(repeating.copy(nextRingAt = now - 30_000), now, ignoreInFlightGrace = true))
        assertEquals(now - 30_000, c.missedAt)
        assertTrue(c.reportMissed)
    }

    @Test
    fun `process killed while ringing - missed, ring state cleared, prayer day remembered`() {
        val alarm = repeating.copy(
            ringingSince = now - 3 * minute, nextRingAt = now - 3 * minute,
            nextRingPrayerEpochDay = 20_000, snoozeCount = 1
        )
        val c = proceed(RingBookkeeping.check(alarm, now))
        assertEquals(now - 3 * minute, c.missedAt)
        assertTrue(c.reportMissed)
        assertNull(c.alarm.ringingSince)
        assertNull(c.alarm.nextRingAt)
        assertEquals(0, c.alarm.snoozeCount)
        assertEquals(20_000L, c.alarm.lastRingPrayerEpochDay)
        assertTrue(c.alarm.enabled)
    }

    @Test
    fun `missed one-time alarm switches itself off`() {
        val c = proceed(RingBookkeeping.check(once.copy(nextRingAt = now - 10 * minute), now))
        assertFalse(c.alarm.enabled)
    }

    @Test
    fun `snooze that never rang (phone off) is missed`() {
        val c = proceed(RingBookkeeping.check(repeating.copy(snoozedUntil = now - 5 * minute, snoozeCount = 2), now))
        assertEquals(now - 5 * minute, c.missedAt)
        assertNull(c.alarm.snoozedUntil)
    }

    @Test
    fun `old misses are cleaned up but not reported`() {
        val c = proceed(RingBookkeeping.check(repeating.copy(nextRingAt = now - 3 * 60 * minute), now))
        assertEquals(now - 3 * 60 * minute, c.missedAt)
        assertFalse(c.reportMissed)
    }

    @Test
    fun `switched-off alarm with a stale time is not reported`() {
        val c = proceed(RingBookkeeping.check(repeating.copy(enabled = false, nextRingAt = now - 10 * minute), now))
        assertNull(c.missedAt)
    }

    @Test
    fun `fresh start clears everything`() {
        val busy = repeating.copy(
            enabled = false, skipUntil = 1, snoozedUntil = 2, snoozeCount = 3, ringingSince = 4,
            nextRingAt = 5, nextRingPrayerEpochDay = 6, lastRingPrayerEpochDay = 7
        )
        assertEquals(repeating.copy(enabled = true), busy.freshStart())
    }
}
