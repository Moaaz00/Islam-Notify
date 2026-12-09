package com.islamnotify.common.data

import com.islamnotify.prayer_times.domain.model.PrayerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.ZoneId

class PrayerInputsTest {

    private fun inputs(config: PrayerConfig) = PrayerInputs(30.0444, 31.2357, config, ZoneId.of("Africa/Cairo"))

    @Test
    fun `fingerprint without daylight saving keeps its old format`() {
        // The fingerprint is persisted (PrayerInputsWatcher): it must not change for users who
        // never switch daylight saving on, or every alarm would be rescheduled after the update.
        assertEquals(
            "30.0444,31.2357|Africa/Cairo|MUSLIM_WORLD_LEAGUE|0|25|0|20|0|20|0|20|0|15|0|20|0|0",
            inputs(PrayerConfig()).fingerprint
        )
    }

    @Test
    fun `switching daylight saving changes the fingerprint`() {
        assertNotEquals(
            inputs(PrayerConfig()).fingerprint,
            inputs(PrayerConfig(isDaylightSavingEnabled = true)).fingerprint
        )
    }
}
