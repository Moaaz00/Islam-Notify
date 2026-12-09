package com.islamnotify.prayer_times.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class SummerTimeWarningTest {

    private val london = ZoneId.of("Europe/London")
    private val july = Instant.parse("2026-07-01T12:00:00Z") // BST in force
    private val january = Instant.parse("2026-01-15T12:00:00Z")

    @Test
    fun `warns when the switch is on and the phone's zone is in summer time`() {
        assertTrue(PrayerConfig(isDaylightSavingEnabled = true).mayAddSummerHourTwice(london, july))
    }

    @Test
    fun `no warning in winter, in zones without summer time, or with the switch off`() {
        assertFalse(PrayerConfig(isDaylightSavingEnabled = true).mayAddSummerHourTwice(london, january))
        assertFalse(PrayerConfig(isDaylightSavingEnabled = true).mayAddSummerHourTwice(ZoneId.of("Asia/Riyadh"), july))
        assertFalse(PrayerConfig(isDaylightSavingEnabled = false).mayAddSummerHourTwice(london, july))
    }
}
