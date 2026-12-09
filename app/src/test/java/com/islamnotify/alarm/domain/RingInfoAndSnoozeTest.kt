package com.islamnotify.alarm.domain

import com.islamnotify.alarm.domain.AlarmTestData.at
import com.islamnotify.alarm.domain.AlarmTestData.fajrOf
import com.islamnotify.alarm.domain.AlarmTestData.fixedAlarm
import com.islamnotify.alarm.domain.AlarmTestData.prayerAlarm
import com.islamnotify.alarm.domain.AlarmTestData.source
import com.islamnotify.alarm.domain.AlarmTestData.tuesday
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RingInfoAndSnoozeTest {

    private val wednesday = tuesday.plusDays(1)

    private fun info(alarm: PrayerAlarm, now: String, date: java.time.LocalDate = tuesday) =
        RingInfo.compute(alarm, if (alarm.kind == AlarmKind.PRAYER) tuesday else null, at(date, now), source)

    // ---------------- info line ----------------

    @Test
    fun `before a prayer says when it comes`() {
        val i = info(prayerAlarm(PrayerTypes.FAJR, -10), "04:20")!!
        assertEquals(RingInfo.Kind.STARTS, i.kind)
        assertEquals(PrayerTypes.FAJR, i.prayer)
        assertEquals(fajrOf(tuesday), i.target)
        assertFalse(i.urgent)
    }

    @Test
    fun `before sunrise talks about sunrise and turns urgent near it`() {
        val calm = info(prayerAlarm(PrayerTypes.SUNRISE, -30), "05:30")!!
        assertEquals(RingInfo.Kind.SUNRISE, calm.kind)
        assertEquals(at(tuesday, "06:00"), calm.target)
        assertFalse(calm.urgent)
        assertTrue(info(prayerAlarm(PrayerTypes.SUNRISE, -30), "05:50")!!.urgent)
    }

    @Test
    fun `at a prayer says when its time ends`() {
        val i = info(prayerAlarm(PrayerTypes.FAJR, 0), "04:40")!!
        assertEquals(RingInfo.Kind.TIME_ENDS, i.kind)
        assertEquals(at(tuesday, "06:00"), i.target)
    }

    @Test
    fun `a before-Fajr alarm snoozed past Fajr switches to the end of Fajr time`() {
        val i = info(prayerAlarm(PrayerTypes.FAJR, -10), "04:50")!!
        assertEquals(RingInfo.Kind.TIME_ENDS, i.kind)
    }

    @Test
    fun `iqama uses its prayer's window`() {
        val i = info(prayerAlarm(PrayerTypes.IQAMA_ZUHR, 0), "12:25")!!
        assertEquals(RingInfo.Kind.TIME_ENDS, i.kind)
        assertEquals(PrayerTypes.ZUHR, i.prayer)
        assertEquals(at(tuesday, "15:30"), i.target)
    }

    @Test
    fun `nothing after sunrise`() = assertNull(info(prayerAlarm(PrayerTypes.SUNRISE, 10), "06:10"))

    @Test
    fun `nothing when the rule lands after the prayer's end`() =
        assertNull(info(prayerAlarm(PrayerTypes.SUNSET, 180), "21:00"))

    @Test
    fun `last third shows the time left before Fajr`() {
        val i = info(prayerAlarm(PrayerTypes.LAST_THIRD, 0), "01:30", wednesday)!!
        assertEquals(RingInfo.Kind.NIGHT_ENDS_AT_FAJR, i.kind)
        assertEquals(fajrOf(wednesday), i.target)
    }

    @Test
    fun `fixed alarm mentions a prayer only when its time ends within the hour`() {
        val near = info(fixedAlarm(5, 30), "05:30")!!
        assertEquals(RingInfo.Kind.TIME_ENDS, near.kind)
        assertEquals(PrayerTypes.FAJR, near.prayer)
        assertNull(info(fixedAlarm(4, 50), "04:50")) // Fajr ends in 70 min
        assertNull(info(fixedAlarm(3, 0), "03:00"))   // no prayer time running
        assertNull(info(fixedAlarm(10, 0), "10:00"))
    }

    // ---------------- snooze ----------------

    @Test
    fun `prayer deadline is the end of the prayer's time`() {
        val d = SnoozePolicy.deadline(prayerAlarm(PrayerTypes.FAJR, -10), tuesday, at(tuesday, "04:20"), source)
        assertEquals(at(tuesday, "06:00"), d)
    }

    @Test
    fun `fixed alarms and passed deadlines have no limit`() {
        assertNull(SnoozePolicy.deadline(fixedAlarm(5, 0), null, at(tuesday, "05:00"), source))
        assertNull(SnoozePolicy.deadline(prayerAlarm(PrayerTypes.SUNSET, 180), tuesday, at(tuesday, "21:00"), source))
    }

    @Test
    fun `snooze length shrinks to fit before the deadline`() {
        val alarm = prayerAlarm(PrayerTypes.SUNRISE, -30)
        val deadline = at(tuesday, "06:00")
        assertEquals(30, SnoozePolicy.maxMinutes(alarm, at(tuesday, "05:00"), deadline))
        assertEquals(10, SnoozePolicy.maxMinutes(alarm, at(tuesday, "05:46"), deadline))
        assertEquals(0, SnoozePolicy.maxMinutes(alarm, at(tuesday, "05:56"), deadline))
        assertEquals(30, SnoozePolicy.maxMinutes(alarm, at(tuesday, "05:00"), null))
    }

    @Test
    fun `the prayer-end limit stays once the end has passed`() {
        // Rang 05:45, five minutes before sunrise; now it's after sunrise.
        val alarm = prayerAlarm(PrayerTypes.SUNRISE, -15)
        val deadline = SnoozePolicy.deadline(alarm, tuesday, at(tuesday, "05:45"), source)
        assertEquals(at(tuesday, "06:00"), deadline)
        assertEquals(0, SnoozePolicy.maxMinutes(alarm, at(tuesday, "06:00"), deadline))
        assertEquals(0, SnoozePolicy.maxMinutes(alarm, at(tuesday, "06:01"), deadline))
    }

    @Test
    fun `no snooze once the allowance is used`() {
        val alarm = prayerAlarm(PrayerTypes.FAJR, -10).copy(maxSnoozes = 3, snoozeCount = 3)
        assertEquals(0, SnoozePolicy.maxMinutes(alarm, at(tuesday, "04:20"), null))
        assertEquals(0, SnoozePolicy.maxMinutes(alarm.copy(maxSnoozes = 0, snoozeCount = 0), at(tuesday, "04:20"), null))
    }

    @Test
    fun `clamp keeps the snooze on the 5-minute grid and inside the limit`() {
        assertEquals(10, SnoozePolicy.clamp(12, 30))
        assertEquals(30, SnoozePolicy.clamp(45, 30))
        assertEquals(10, SnoozePolicy.clamp(25, 10))
        assertEquals(5, SnoozePolicy.clamp(1, 30))
        assertEquals(0, SnoozePolicy.clamp(10, 0))
    }

    @Test
    fun `new alarms default to a 5-minute snooze`() {
        assertEquals(5, AlarmDefaults.SNOOZE_MINUTES)
        assertEquals(5, PrayerAlarm(kind = AlarmKind.FIXED).lastSnoozeMinutes)
        assertEquals(5, PrayerAlarm(kind = AlarmKind.PRAYER).lastSnoozeMinutes)
    }
}
