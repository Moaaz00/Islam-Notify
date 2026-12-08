package com.islamnotify.calendar.domain

import com.islamnotify.calendar.domain.model.CalendarMode
import com.islamnotify.calendar.domain.model.HijriDate
import com.islamnotify.calendar.domain.model.IslamicOccasion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.chrono.HijrahChronology
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit

class MonthBuilderTest {

    private val today = LocalDate.of(2026, 12, 8) // 28 Jumada al-Akhirah 1448 (Umm al-Qura)

    /** The exact expression CalendarRepositoryImpl.getHijriDate used before this feature. */
    private fun legacyHijri(date: LocalDate, offset: Int): HijriDate {
        val h = HijrahChronology.INSTANCE.date(date).plus(offset.toLong(), ChronoUnit.DAYS)
        return HijriDate(h.get(ChronoField.YEAR), h.get(ChronoField.MONTH_OF_YEAR), h.get(ChronoField.DAY_OF_MONTH))
    }

    @Test
    fun `toHijri matches the app's existing conversion for every offset`() {
        assertEquals(HijriDate(1448, 6, 28), HijriCalendar.toHijri(today, 0))
        for (offset in -2..2) {
            var d = LocalDate.of(2026, 1, 1)
            repeat(800) {
                assertEquals(legacyHijri(d, offset), HijriCalendar.toHijri(d, offset))
                d = d.plusDays(1)
            }
        }
    }

    @Test
    fun `hijri pages run from day 1 to the month's last day for every offset`() {
        for (offset in -2..2) {
            val first = MonthBuilder.pageOf(CalendarMode.HIJRI, LocalDate.of(2026, 1, 1), offset)
            for (page in first until first + 30) {
                val month = MonthBuilder.build(CalendarMode.HIJRI, page, offset, today, DayOfWeek.SATURDAY)
                val days = month.days
                assertTrue(days.size == 29 || days.size == 30)
                days.forEachIndexed { i, day ->
                    assertEquals(i + 1, day.hijri.day)
                    assertEquals(days[0].hijri.month, day.hijri.month)
                    assertEquals(days[0].date.plusDays(i.toLong()), day.date)
                }
                // The next shown day starts a new Hijri month.
                assertEquals(1, HijriCalendar.toHijri(days.last().date.plusDays(1), offset).day)
            }
        }
    }

    @Test
    fun `adjustment shifts the hijri page to match the shown date`() {
        for (offset in -2..2) {
            val page = MonthBuilder.pageOf(CalendarMode.HIJRI, today, offset)
            val month = MonthBuilder.build(CalendarMode.HIJRI, page, offset, today, DayOfWeek.SUNDAY)
            val todayCell = month.days.single { it.isToday }
            assertEquals(legacyHijri(today, offset), todayCell.hijri)
        }
    }

    @Test
    fun `gregorian page is the whole gregorian month`() {
        val page = MonthBuilder.pageOf(CalendarMode.GREGORIAN, today, 0)
        val month = MonthBuilder.build(CalendarMode.GREGORIAN, page, 0, today, DayOfWeek.SUNDAY)
        assertEquals(31, month.days.size)
        assertEquals(LocalDate.of(2026, 12, 1), month.first.date)
        assertEquals(LocalDate.of(2026, 12, 31), month.last.date)
        assertEquals(today, month.days.single { it.isToday }.date)
        // Consecutive gregorian pages are consecutive months.
        val next = MonthBuilder.build(CalendarMode.GREGORIAN, page + 1, 0, today, DayOfWeek.SUNDAY)
        assertEquals(LocalDate.of(2027, 1, 1), next.first.date)
    }

    @Test
    fun `cells start on the requested first day of the week`() {
        val page = MonthBuilder.pageOf(CalendarMode.GREGORIAN, today, 0)
        // 1 Dec 2026 is a Tuesday.
        mapOf(DayOfWeek.SUNDAY to 2, DayOfWeek.MONDAY to 1, DayOfWeek.SATURDAY to 3).forEach { (start, lead) ->
            val cells = MonthBuilder.build(CalendarMode.GREGORIAN, page, 0, today, start).cells
            assertEquals(MonthBuilder.CELLS, cells.size)
            repeat(lead) { assertNull(cells[it]) }
            assertEquals(LocalDate.of(2026, 12, 1), cells[lead]!!.date)
            // Every column keeps one weekday.
            cells.forEachIndexed { i, cell ->
                if (cell != null) assertEquals(start.plus((i % 7).toLong()), cell.date.dayOfWeek)
            }
        }
    }

    @Test
    fun `first and last pages build at the extreme offsets`() {
        for (mode in CalendarMode.entries) {
            for (offset in listOf(-2, 2)) {
                MonthBuilder.build(mode, 0, offset, today, DayOfWeek.SUNDAY)
                MonthBuilder.build(mode, MonthBuilder.pageCount(mode) - 1, offset, today, DayOfWeek.SUNDAY)
            }
        }
        assertEquals(0, MonthBuilder.pageOf(CalendarMode.HIJRI, LocalDate.of(1800, 1, 1), 0))
        assertEquals(
            MonthBuilder.pageCount(CalendarMode.GREGORIAN) - 1,
            MonthBuilder.pageOf(CalendarMode.GREGORIAN, LocalDate.of(2300, 1, 1), 0)
        )
    }

    @Test
    fun `occasions follow the events rules`() {
        assertEquals(listOf(IslamicOccasion.ARAFAH), IslamicOccasions.on(HijriDate(1448, 12, 9)))
        assertEquals(listOf(IslamicOccasion.EID_AL_ADHA), IslamicOccasions.on(HijriDate(1448, 12, 10)))
        assertEquals(
            listOf(IslamicOccasion.DHU_AL_HIJJAH_MONTH, IslamicOccasion.DHU_AL_HIJJAH_FIRST_TEN),
            IslamicOccasions.on(HijriDate(1448, 12, 1))
        )
        assertEquals(listOf(IslamicOccasion.WHITE_DAYS), IslamicOccasions.on(HijriDate(1448, 6, 14)))
        assertEquals(emptyList<IslamicOccasion>(), IslamicOccasions.on(HijriDate(1448, 9, 14)))
        assertEquals(emptyList<IslamicOccasion>(), IslamicOccasions.on(HijriDate(1448, 12, 13)))
        assertEquals(listOf(IslamicOccasion.ASHURA), IslamicOccasions.on(HijriDate(1448, 1, 10)))
        assertEquals(emptyList<IslamicOccasion>(), IslamicOccasions.on(HijriDate(1448, 6, 12)))
        assertEquals(listOf(IslamicOccasion.RAMADAN_MONTH), IslamicOccasions.on(HijriDate(1448, 9, 1)))
        assertEquals(listOf(IslamicOccasion.RAMADAN_LAST_TEN), IslamicOccasions.on(HijriDate(1448, 9, 21)))
        assertEquals(emptyList<IslamicOccasion>(), IslamicOccasions.on(HijriDate(1448, 9, 20)))
        assertEquals(listOf(IslamicOccasion.EID_AL_FITR), IslamicOccasions.on(HijriDate(1448, 10, 1)))
        assertEquals(listOf(IslamicOccasion.SHAWWAL_FASTING), IslamicOccasions.on(HijriDate(1448, 10, 2)))
        assertEquals(listOf(IslamicOccasion.TASUA), IslamicOccasions.on(HijriDate(1448, 1, 9)))
    }
}
