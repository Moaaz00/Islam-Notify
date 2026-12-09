package com.islamnotify.common.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeKeyboardInputTest {

    @Test
    fun `12-hour display and 24-hour conversion handle midnight, noon, AM, and PM`() {
        assertEquals(12, displayTimeHour(0, is24Hour = false))
        assertEquals(1, displayTimeHour(1, is24Hour = false))
        assertEquals(11, displayTimeHour(11, is24Hour = false))
        assertEquals(12, displayTimeHour(12, is24Hour = false))
        assertEquals(1, displayTimeHour(13, is24Hour = false))
        assertEquals(11, displayTimeHour(23, is24Hour = false))

        assertEquals(0, toHour24(12, isPm = false, is24Hour = false))
        assertEquals(1, toHour24(1, isPm = false, is24Hour = false))
        assertEquals(11, toHour24(11, isPm = false, is24Hour = false))
        assertEquals(12, toHour24(12, isPm = true, is24Hour = false))
        assertEquals(13, toHour24(1, isPm = true, is24Hour = false))
        assertEquals(23, toHour24(11, isPm = true, is24Hour = false))
    }

    @Test
    fun `24-hour display and conversion preserve 0 through 23`() {
        for (h in 0..23) {
            assertEquals(h, displayTimeHour(h, is24Hour = true))
            assertEquals(h, toHour24(h, isPm = false, is24Hour = true))
            assertEquals(h, toHour24(h, isPm = true, is24Hour = true))
        }
    }

    @Test
    fun `extractAsciiDigits normalizes Arabic-Indic digits and strips non-digits`() {
        assertEquals("07", extractAsciiDigits("٠٧"))
        assertEquals("2345", extractAsciiDigits("٢٣:٤٥"))
        assertEquals("09", extractAsciiDigits(" 0a9!"))
        assertEquals("", extractAsciiDigits("abc"))
    }

    @Test
    fun `12-hour acceptTimeDigits rejects 00 and values over 12 while allowing leading zero and rolling 3rd digit`() {
        assertEquals("", acceptTimeDigits("", max = 12, allowDoubleZero = false))
        assertEquals("0", acceptTimeDigits("0", max = 12, allowDoubleZero = false))
        assertNull(acceptTimeDigits("00", max = 12, allowDoubleZero = false))
        assertEquals("07", acceptTimeDigits("07", max = 12, allowDoubleZero = false))
        assertEquals("07", acceptTimeDigits("٠٧", max = 12, allowDoubleZero = false))
        assertEquals("12", acceptTimeDigits("12", max = 12, allowDoubleZero = false))
        assertNull(acceptTimeDigits("13", max = 12, allowDoubleZero = false))

        // Rolling 3rd digit when cursor is at end of existing 2-digit value
        assertEquals("5", acceptTimeDigits("045", max = 12, allowDoubleZero = false))
        assertEquals("12", acceptTimeDigits("012", max = 12, allowDoubleZero = false))
        assertEquals("0", acceptTimeDigits("040", max = 12, allowDoubleZero = false))
        assertEquals("0", acceptTimeDigits("000", max = 12, allowDoubleZero = false))
    }

    @Test
    fun `24-hour and minute acceptTimeDigits allow 00 and enforce upper bounds`() {
        assertEquals("00", acceptTimeDigits("00", max = 23, allowDoubleZero = true))
        assertEquals("23", acceptTimeDigits("23", max = 23, allowDoubleZero = true))
        assertNull(acceptTimeDigits("24", max = 23, allowDoubleZero = true))

        assertEquals("00", acceptTimeDigits("00", max = 59, allowDoubleZero = true))
        assertEquals("59", acceptTimeDigits("59", max = 59, allowDoubleZero = true))
        assertNull(acceptTimeDigits("60", max = 59, allowDoubleZero = true))
        assertEquals("45", acceptTimeDigits("345", max = 59, allowDoubleZero = true))
        assertEquals("9", acceptTimeDigits("599", max = 59, allowDoubleZero = true))
    }
}
