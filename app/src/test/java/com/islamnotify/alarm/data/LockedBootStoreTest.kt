package com.islamnotify.alarm.data

import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.domain.PrayerAlarm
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

    @Test
    fun `unreadable data starts empty instead of crashing`() {
        storage.value = "{not json"
        assertTrue(store.snapshot().rings.isEmpty())
        store.putRing(fajr, at = 2_000L)
        assertEquals(1, store.snapshot().rings.size)
    }
}
