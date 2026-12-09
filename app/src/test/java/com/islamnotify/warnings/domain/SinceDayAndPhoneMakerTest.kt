package com.islamnotify.warnings.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class SinceDayAndPhoneMakerTest {

    private val cairo = ZoneId.of("Africa/Cairo")
    private fun at(text: String) = LocalDateTime.parse(text).atZone(cairo).toInstant().toEpochMilli()

    // Wednesday 9 Dec 2026, 10:00.
    private val now = at("2026-12-09T10:00")

    @Test
    fun oneCalendarDayAgo_isYesterday() {
        assertEquals(SinceDay.Yesterday, SinceDay.of(at("2026-12-08T09:00"), now, cairo))
        // Late yesterday evening is still "yesterday".
        assertEquals(SinceDay.Yesterday, SinceDay.of(at("2026-12-08T23:59"), now, cairo))
    }

    @Test
    fun twoToSixDaysAgo_isTheWeekday() {
        assertEquals(SinceDay.Weekday(DayOfWeek.MONDAY), SinceDay.of(at("2026-12-07T20:00"), now, cairo))
        assertEquals(SinceDay.Weekday(DayOfWeek.THURSDAY), SinceDay.of(at("2026-12-03T08:00"), now, cairo))
    }

    @Test
    fun sevenDaysOrMore_isTheDate() {
        assertEquals(SinceDay.Date(LocalDate.of(2026, 12, 2)), SinceDay.of(at("2026-12-02T08:00"), now, cairo))
        assertEquals(SinceDay.Date(LocalDate.of(2026, 10, 1)), SinceDay.of(at("2026-10-01T08:00"), now, cairo))
    }

    @Test
    fun sameDayAfterAClockChange_isYesterday() {
        assertEquals(SinceDay.Yesterday, SinceDay.of(at("2026-12-09T01:00"), now, cairo))
    }

    @Test
    fun usesTheGivenZone() {
        // 23:30 on the 7th in Cairo is already the 8th in Tokyo.
        val since = at("2026-12-07T23:30")
        val tokyo = ZoneId.of("Asia/Tokyo")
        assertEquals(SinceDay.Weekday(DayOfWeek.MONDAY), SinceDay.of(since, now, cairo))
        assertEquals(SinceDay.Yesterday, SinceDay.of(since, now, tokyo))
    }

    @Test
    fun phoneMaker_families() {
        assertEquals(PhoneMaker(PhoneFamily.SAMSUNG, "Samsung"), PhoneMaker.of("samsung", "samsung"))
        assertEquals(PhoneMaker(PhoneFamily.XIAOMI, "Redmi"), PhoneMaker.of("Redmi", "Xiaomi"))
        assertEquals(PhoneMaker(PhoneFamily.XIAOMI, "POCO"), PhoneMaker.of("POCO", "Xiaomi"))
        assertEquals(PhoneMaker(PhoneFamily.OPPO, "OnePlus"), PhoneMaker.of("OnePlus", "OnePlus"))
        assertEquals(PhoneMaker(PhoneFamily.OPPO, "realme"), PhoneMaker.of("realme", "realme"))
        assertEquals(PhoneMaker(PhoneFamily.VIVO, "iQOO"), PhoneMaker.of("iQOO", "vivo"))
        assertEquals(PhoneMaker(PhoneFamily.HUAWEI, "HONOR"), PhoneMaker.of("HONOR", "HONOR"))
    }

    @Test
    fun phoneMaker_unknownBrandFallsBackToTheManufacturer() {
        assertEquals(PhoneMaker(PhoneFamily.XIAOMI, "Xiaomi"), PhoneMaker.of("SomeSubBrand", "Xiaomi"))
    }

    @Test
    fun phoneMaker_others() {
        assertEquals(PhoneMaker(PhoneFamily.OTHER, null), PhoneMaker.of("google", "Google"))
        assertEquals(PhoneMaker(PhoneFamily.OTHER, null), PhoneMaker.of(null, null))
        assertEquals(PhoneMaker(PhoneFamily.OTHER, null), PhoneMaker.of("", "unknown"))
    }
}
