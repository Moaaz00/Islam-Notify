package com.islamnotify.alarm.domain

import com.islamnotify.alarm.domain.AlarmTestData.at
import com.islamnotify.alarm.domain.AlarmTestData.fajrOf
import com.islamnotify.alarm.domain.AlarmTestData.fixedAlarm
import com.islamnotify.alarm.domain.AlarmTestData.prayerAlarm
import com.islamnotify.alarm.domain.AlarmTestData.source
import com.islamnotify.alarm.domain.AlarmTestData.tuesday
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class NextRingCalculatorTest {

    @Test
    fun weeklySkipReachesFollowingFriday() {
        val friday = tuesday.plusDays(3)
        val alarm = fixedAlarm(6, 0, DayOfWeek.FRIDAY).copy(
            skipUntil = at(friday, "06:00").toInstant().toEpochMilli()
        )
        assertEquals(at(friday.plusWeeks(1), "06:00"), next(alarm, at(tuesday, "09:00"))?.ringAt)
    }

    @Test
    fun skippedPrayerStaysSkippedWhenTimeMovesLater() {
        val alarm = prayerAlarm(PrayerTypes.FAJR, 0).copy(
            skippedPrayerEpochDay = tuesday.toEpochDay(),
            skipUntil = fajrOf(tuesday).minusMinutes(5).toInstant().toEpochMilli()
        )
        assertEquals(tuesday.plusDays(1), next(alarm, at(tuesday, "00:00"))?.prayerDate)
    }

    private val wednesday = tuesday.plusDays(1)

    private fun next(alarm: PrayerAlarm, after: java.time.ZonedDateTime) =
        NextRingCalculator.next(alarm, after, source)

    @Test
    fun `before Fajr rings today when still ahead`() {
        val plan = next(prayerAlarm(PrayerTypes.FAJR, -10), at(tuesday, "03:00"))!!
        assertEquals(fajrOf(tuesday).minusMinutes(10), plan.ringAt)
        assertEquals(tuesday, plan.prayerDate)
    }

    @Test
    fun `before Fajr moves to tomorrow once passed, following tomorrow's Fajr`() {
        val plan = next(prayerAlarm(PrayerTypes.FAJR, -10), at(tuesday, "22:00"))!!
        assertEquals(fajrOf(wednesday).minusMinutes(10), plan.ringAt)
        assertEquals(wednesday, plan.prayerDate)
    }

    @Test
    fun `a ring exactly at 'after' is not repeated`() {
        val ring = fajrOf(tuesday).minusMinutes(10)
        val plan = next(prayerAlarm(PrayerTypes.FAJR, -10), ring)!!
        assertEquals(fajrOf(wednesday).minusMinutes(10), plan.ringAt)
    }

    @Test
    fun `repeat days pick the next matching weekday`() {
        val plan = next(prayerAlarm(PrayerTypes.ZUHR, 0, DayOfWeek.FRIDAY), at(tuesday, "13:00"))!!
        assertEquals(at(LocalDate.of(2026, 1, 16), "12:00"), plan.ringAt)
        assertEquals(DayOfWeek.FRIDAY, plan.ringAt.dayOfWeek)
    }

    @Test
    fun `last third of yesterday's night is found this morning`() {
        // Prayer day Tuesday -> last third falls Wednesday 01:30.
        val plan = next(prayerAlarm(PrayerTypes.LAST_THIRD, 0), at(wednesday, "00:30"))!!
        assertEquals(at(wednesday, "01:30"), plan.ringAt)
        assertEquals(tuesday, plan.prayerDate)
    }

    @Test
    fun `repeat days are the day it actually rings`() {
        val thursday = tuesday.plusDays(2)
        val plan = next(prayerAlarm(PrayerTypes.LAST_THIRD, -30, DayOfWeek.THURSDAY), at(tuesday, "12:00"))!!
        assertEquals(at(thursday, "01:00"), plan.ringAt)
        assertEquals(wednesday, plan.prayerDate) // Wednesday night's last third
    }

    @Test
    fun `rule crossing midnight rings on the next calendar day`() {
        // Isha 19:30 + 5 h = 00:30 Wednesday, from Tuesday's prayer day.
        val plan = next(prayerAlarm(PrayerTypes.ISHA, 300, DayOfWeek.WEDNESDAY), at(tuesday, "12:00"))!!
        assertEquals(at(wednesday, "00:30"), plan.ringAt)
        assertEquals(tuesday, plan.prayerDate)
    }

    @Test
    fun `skip next time skips exactly one ring`() {
        val first = fajrOf(tuesday).minusMinutes(10)
        val alarm = prayerAlarm(PrayerTypes.FAJR, -10).copy(skipUntil = first.toInstant().toEpochMilli())
        val plan = next(alarm, at(tuesday, "03:00"))!!
        assertEquals(fajrOf(wednesday).minusMinutes(10), plan.ringAt)
    }

    @Test
    fun `iqama alarms follow the iqama time`() {
        val plan = next(prayerAlarm(PrayerTypes.IQAMA_FAJR, -5), at(tuesday, "03:00"))!!
        assertEquals(fajrOf(tuesday).plusMinutes(20), plan.ringAt)
    }

    @Test
    fun `a prayer day that already rang is not rung again`() {
        // Tuesday already rang; then prayer times moved later, so Tuesday's rule time (04:23 here)
        // is ahead of "now" again. It must not ring a second time.
        val alarm = prayerAlarm(PrayerTypes.FAJR, -10).copy(lastRingPrayerEpochDay = tuesday.toEpochDay())
        val plan = next(alarm, at(tuesday, "04:20"))!!
        assertEquals(fajrOf(tuesday.plusDays(1)).minusMinutes(10), plan.ringAt)
        assertEquals(tuesday.plusDays(1), plan.prayerDate)
    }

    @Test
    fun `fixed alarm in the repeated DST hour rings once`() {
        val london = ZoneId.of("Europe/London")
        // 2026-10-25: clocks go 02:00 -> 01:00, so 01:30 happens twice. After the first 01:30
        // (summer time) the next ring is tomorrow, not the second 01:30 an hour later.
        val first = LocalDateTime.of(2026, 10, 25, 1, 30).atZone(london)
        val plan = NextRingCalculator.next(fixedAlarm(1, 30), first, PrayerDaySource { null })!!
        assertEquals(LocalDate.of(2026, 10, 26), plan.ringAt.toLocalDate())
    }

    @Test
    fun `disabled alarm has no ring`() {
        assertNull(next(prayerAlarm(PrayerTypes.FAJR, -10).copy(enabled = false), at(tuesday, "03:00")))
    }

    @Test
    fun `no prayer data means no ring for prayer alarms`() {
        val empty = PrayerDaySource { null }
        assertNull(NextRingCalculator.next(prayerAlarm(PrayerTypes.FAJR, 0), at(tuesday, "03:00"), empty))
    }

    @Test
    fun `fixed alarm rings tomorrow once today's time has passed`() {
        val plan = next(fixedAlarm(7, 30), at(tuesday, "08:00"))!!
        assertEquals(at(wednesday, "07:30"), plan.ringAt)
        assertNull(plan.prayerDate)
    }

    @Test
    fun `fixed alarm works without any prayer data`() {
        val plan = NextRingCalculator.next(fixedAlarm(7, 30), at(tuesday, "06:00"), PrayerDaySource { null })!!
        assertEquals(at(tuesday, "07:30"), plan.ringAt)
    }

    @Test
    fun `fixed alarm inside a DST gap rings one hour later`() {
        val london = ZoneId.of("Europe/London")
        // 2026-03-29: clocks go 01:00 -> 02:00, so 01:30 doesn't exist.
        val after = LocalDateTime.of(2026, 3, 28, 23, 0).atZone(london)
        val plan = NextRingCalculator.next(fixedAlarm(1, 30), after, PrayerDaySource { null })!!
        assertEquals(LocalDateTime.of(2026, 3, 29, 2, 30).atZone(london), plan.ringAt)
    }
}
