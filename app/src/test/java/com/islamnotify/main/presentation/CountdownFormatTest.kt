package com.islamnotify.main.presentation

import com.islamnotify.main.presentation.CountdownFormat.SpokenUnit
import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownFormatTest {

    @Test
    fun `from one hour up the clock is H-MM-SS, like the notification's chronometer`() {
        assertEquals("3:23:50", CountdownFormat.clock(3, 23, 50))
        assertEquals("1:00:00", CountdownFormat.clock(1, 0, 0))
        assertEquals("12:05:09", CountdownFormat.clock(12, 5, 9))
    }

    @Test
    fun `in the last hour the clock is MM-SS with no zero hour`() {
        assertEquals("59:59", CountdownFormat.clock(0, 59, 59))
        assertEquals("05:07", CountdownFormat.clock(0, 5, 7))
        assertEquals("00:00", CountdownFormat.clock(0, 0, 0))
    }

    @Test
    fun `negative or out of range values are clamped`() {
        assertEquals("00:00", CountdownFormat.clock(-1, -5, -9))
        assertEquals("2:59:59", CountdownFormat.clock(2, 75, 61))
    }

    @Test
    fun `digits follow the locale's zero digit`() {
        assertEquals("٣:٢٣:٥٠", CountdownFormat.clock(3, 23, 50, zeroDigit = '٠'))
        assertEquals("٠٥:٠٧", CountdownFormat.clock(0, 5, 7, zeroDigit = '٠'))
        assertEquals("۱:۰۰:۰۹", CountdownFormat.clock(1, 0, 9, zeroDigit = '۰'))
    }

    @Test
    fun `the digit set starts at the zero digit`() {
        assertEquals(('0'..'9').toList(), CountdownFormat.digits('0'))
        assertEquals("٠١٢٣٤٥٦٧٨٩".toList(), CountdownFormat.digits('٠'))
    }

    @Test
    fun `spoken countdown names hours and minutes, then minutes, then seconds`() {
        assertEquals(listOf(SpokenUnit.HOUR to 3, SpokenUnit.MINUTE to 23), CountdownFormat.spokenParts(3, 23, 50))
        assertEquals(listOf(SpokenUnit.HOUR to 2), CountdownFormat.spokenParts(2, 0, 40))
        assertEquals(listOf(SpokenUnit.MINUTE to 5), CountdownFormat.spokenParts(0, 5, 7))
        assertEquals(listOf(SpokenUnit.SECOND to 42), CountdownFormat.spokenParts(0, 0, 42))
        assertEquals(listOf(SpokenUnit.SECOND to 0), CountdownFormat.spokenParts(0, 0, 0))
    }

    @Test
    fun `the template splits around the clock and keeps its spaces as no-break spaces`() {
        assertEquals("in\u00A0" to "", CountdownFormat.splitTemplate("in %1\$s"))
        assertEquals("بعد\u00A0" to "", CountdownFormat.splitTemplate("بعد %1\$s"))
        assertEquals("" to "\u00A0left", CountdownFormat.splitTemplate("%1\$s left"))
        assertEquals("no\u00A0clock" to "", CountdownFormat.splitTemplate("no clock"))
    }

    @Test
    fun `hms formats hours, minutes and seconds and omits zero hours`() {
        assertEquals("2h 14m 38s", CountdownFormat.hms(2, 14, 38, "h", "m", "s"))
        assertEquals("2h 0m 5s", CountdownFormat.hms(2, 0, 5, "h", "m", "s"))
        assertEquals("14m 38s", CountdownFormat.hms(0, 14, 38, "h", "m", "s"))
        assertEquals("5m 7s", CountdownFormat.hms(0, 5, 7, "h", "m", "s"))
        assertEquals("38s", CountdownFormat.hms(0, 0, 38, "h", "m", "s"))
        assertEquals("0s", CountdownFormat.hms(0, 0, 0, "h", "m", "s"))
    }

    @Test
    fun `hms clamps out of range values and localizes digits`() {
        assertEquals("0s", CountdownFormat.hms(-1, -5, -9, "h", "m", "s"))
        assertEquals("2h 59m 59s", CountdownFormat.hms(2, 75, 61, "h", "m", "s"))
        assertEquals("٢س ١٤د ٣٨ث", CountdownFormat.hms(2, 14, 38, "س", "د", "ث", zeroDigit = '٠'))
        assertEquals("١٤د ٣٨ث", CountdownFormat.hms(0, 14, 38, "س", "د", "ث", zeroDigit = '٠'))
        assertEquals("٣٨ث", CountdownFormat.hms(0, 0, 38, "س", "د", "ث", zeroDigit = '٠'))
    }
}
