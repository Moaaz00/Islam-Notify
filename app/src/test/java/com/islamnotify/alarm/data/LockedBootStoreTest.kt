package com.islamnotify.alarm.data

import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.freshStart
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class LockedBootStoreTest {

    private class MemoryStorage : LockedBootStore.Storage {
        var value: String? = null
        override fun read() = value
        override fun write(value: String) {
            this.value = value
        }
    }

    private val storage = MemoryStorage()
    private val store = LockedBootStore(storage)

    private val fajr = PrayerAlarm(
        id = 4, kind = AlarmKind.PRAYER, prayer = PrayerTypes.FAJR, offsetMinutes = -10,
        repeatDays = setOf(DayOfWeek.FRIDAY), name = "Wake up for Fajr", nameIsCustom = true,
        sound = AlarmSound.AppRecording("azhan_alminshawy"), vibrate = false, maxSnoozes = 2,
        snoozeCount = 1, lastSnoozeMinutes = 15, nextRingAt = 1_000L
    )

    @Test
    fun `a registered ring is kept with everything needed to ring it`() {
        store.putRing(fajr, at = 2_000L)
        val ring = store.ring(4)!!
        assertEquals(2_000L, ring.at)
        val back = ring.toAlarm()
        assertEquals(fajr.kind, back.kind)
        assertEquals(fajr.prayer, back.prayer)
        assertEquals(fajr.offsetMinutes, back.offsetMinutes)
        assertEquals(fajr.repeatDays, back.repeatDays)
        assertEquals(fajr.name, back.name)
        assertEquals(fajr.sound, back.sound)
        assertEquals(fajr.vibrate, back.vibrate)
        assertEquals(fajr.maxSnoozes, back.maxSnoozes)
        assertEquals(fajr.snoozeCount, back.snoozeCount)
        assertEquals(fajr.lastSnoozeMinutes, back.lastSnoozeMinutes)
        assertEquals(1_000L, back.nextRingAt)
    }

    @Test
    fun `re-registering replaces the old copy`() {
        store.putRing(fajr, at = 2_000L)
        store.putRing(fajr, at = 3_000L)
        assertEquals(listOf(3_000L), store.snapshot().rings.map { it.at })
    }

    @Test
    fun `deleting or switching off removes the copy, so it can't ring after a locked restart`() {
        store.putRing(fajr, at = 2_000L)
        store.putRing(fajr.copy(id = 5), at = 2_500L)
        store.removeRing(4)
        assertNull(store.ring(4))
        assertEquals(listOf(5L), store.snapshot().rings.map { it.id })
    }

    @Test
    fun `outcomes are drained once, in order`() {
        store.addOutcome(LockedOutcome(4, 1_000L, snoozedUntil = 1_600L, snoozeCount = 2))
        store.addOutcome(LockedOutcome(4, 1_000L, ended = true))
        val drained = store.drainOutcomes()
        assertEquals(2, drained.size)
        assertEquals(1_600L, drained[0].snoozedUntil)
        assertTrue(drained[1].ended)
        assertTrue(store.drainOutcomes().isEmpty())
    }

    // ---------------------------------------------------------------- stop before unlock

    private val zone = java.time.ZoneId.of("Africa/Cairo")
    private fun ms(date: String, time: String) =
        java.time.LocalDateTime.parse("${date}T$time").atZone(zone).toInstant().toEpochMilli()

    /** A daily 07:30 alarm whose Tuesday ring is registered, Wednesday's known as the following one. */
    private val daily = PrayerAlarm(
        id = 9, kind = AlarmKind.FIXED, hour = 7, minute = 30, repeatDays = DayOfWeek.values().toSet(),
        nextRingAt = ms("2026-01-13", "07:30")
    )

    @Test
    fun `stop before unlock - recorded, next ring registered, applied at unlock without snooze or missed`() {
        store.putRing(daily, at = daily.nextRingAt!!, followingAt = ms("2026-01-14", "07:30"))
        val stoppedAt = ms("2026-01-13", "07:31")

        // Before unlock (what AndroidAlarmScheduler.endLocked does): record it, register the next ring.
        val ring = store.ring(9)!!
        store.addOutcome(LockedOutcome(9, ring.regularRingAt, ended = true))
        val next = ring.next(stoppedAt)!!
        store.putRing(next.toAlarm(), next.at, next.followingAt)
        assertEquals(ms("2026-01-14", "07:30"), store.ring(9)!!.at)

        // After unlock: the outcome is applied to Room's row.
        val outcome = store.drainOutcomes().single()
        val applied = outcome.applyTo(daily)!!
        assertNull(applied.snoozedUntil)
        assertEquals(0, applied.snoozeCount)
        assertNull(applied.nextRingAt)
        assertTrue(applied.enabled) // repeating: stays on

        // …so the scheduler reports nothing as missed and registers Wednesday, same as the copy.
        val unlockAt = ms("2026-01-13", "07:40")
        val check = com.islamnotify.alarm.domain.RingBookkeeping.check(applied, unlockAt)
                as com.islamnotify.alarm.domain.RingBookkeeping.Check.Proceed
        assertNull(check.missedAt)
        val plan = com.islamnotify.alarm.domain.NextRingCalculator.next(
            applied,
            java.time.Instant.ofEpochMilli(unlockAt).atZone(zone),
            com.islamnotify.alarm.domain.PrayerDaySource { null }
        )!!
        assertEquals(ms("2026-01-14", "07:30"), plan.ringAt.toInstant().toEpochMilli())
    }

    @Test
    fun `one-time alarm stopped before unlock gets no next ring and is switched off at unlock`() {
        val once = daily.copy(id = 10, repeatDays = emptySet())
        store.putRing(once, at = once.nextRingAt!!, followingAt = null)
        assertNull(store.ring(10)!!.next(ms("2026-01-13", "07:31")))
        val applied = LockedOutcome(10, once.nextRingAt, ended = true).applyTo(once)!!
        assertEquals(false, applied.enabled)
    }

    @Test
    fun `snooze before unlock is applied as a snooze`() {
        val applied = LockedOutcome(9, daily.nextRingAt, snoozedUntil = ms("2026-01-13", "07:40"), snoozeCount = 1)
            .applyTo(daily)!!
        assertEquals(ms("2026-01-13", "07:40"), applied.snoozedUntil)
        assertEquals(1, applied.snoozeCount)
    }

    @Test
    fun `an outcome for an earlier ring than Room's is ignored`() {
        val moved = daily.copy(nextRingAt = ms("2026-01-14", "07:30"))
        assertNull(LockedOutcome(9, daily.nextRingAt, ended = true).applyTo(moved))
    }

    @Test
    fun `outcomes chain across two rings before unlock - a snooze on the following ring is kept`() {
        // Tue 07:30 stopped before unlock -> Wed 07:30 registered from the copy -> Wed snoozed
        // until 07:40 -> unlock at 07:35.
        val tuesdayStopped = LockedOutcome(9, daily.nextRingAt, ended = true)
        val wednesdaySnoozed = LockedOutcome(
            9, ms("2026-01-14", "07:30"), snoozedUntil = ms("2026-01-14", "07:40"), snoozeCount = 1
        )
        val afterTuesday = tuesdayStopped.applyTo(daily)!!
        assertNull(afterTuesday.nextRingAt)
        // Only as the next outcome of the same run, after one that ended its ring:
        assertNull(wednesdaySnoozed.applyTo(afterTuesday, afterEndedInSameRun = false))
        val afterWednesday = wednesdaySnoozed.applyTo(afterTuesday, afterEndedInSameRun = true)!!
        assertEquals(ms("2026-01-14", "07:30"), afterWednesday.nextRingAt)
        assertEquals(ms("2026-01-14", "07:40"), afterWednesday.snoozedUntil)
        assertEquals(1, afterWednesday.snoozeCount)
        // At unlock (07:35) the snooze is still ahead: nothing missed, the snooze stays registered.
        val check = com.islamnotify.alarm.domain.RingBookkeeping.check(afterWednesday, ms("2026-01-14", "07:35"))
                as com.islamnotify.alarm.domain.RingBookkeeping.Check.Proceed
        assertNull(check.missedAt)
        assertEquals(ms("2026-01-14", "07:40"), check.alarm.snoozedUntil)
    }

    @Test
    fun `an outcome is ignored on a row the user changed after unlocking`() {
        // New time saved (freshStart: no ring, no snooze) before the outcomes were applied.
        val edited = daily.copy(hour = 8).freshStart()
        assertNull(LockedOutcome(9, daily.nextRingAt, ended = true).applyTo(edited))
        assertNull(
            LockedOutcome(9, daily.nextRingAt, snoozedUntil = ms("2026-01-13", "07:40"), snoozeCount = 1)
                .applyTo(edited)
        )
    }

    @Test
    fun `outcomes are removed only once applied`() {
        store.addOutcome(LockedOutcome(1, 1L, ended = true))
        store.addOutcome(LockedOutcome(2, 2L, ended = true))
        store.dropOutcomes(1)
        assertEquals(listOf(2L), store.outcomes().map { it.id })
    }

    @Test
    fun `leftover copies of deleted alarms are dropped`() {
        store.putRing(daily, at = 1L)
        store.putRing(daily.copy(id = 11), at = 2L)
        assertEquals(listOf(11L), store.retainOnly(setOf(9L)))
        assertEquals(listOf(9L), store.snapshot().rings.map { it.id })
    }

    @Test
    fun `unreadable data starts empty instead of crashing`() {
        storage.value = "{not json"
        assertTrue(store.snapshot().rings.isEmpty())
        store.putRing(fajr, at = 2_000L)
        assertEquals(1, store.snapshot().rings.size)
    }
}
