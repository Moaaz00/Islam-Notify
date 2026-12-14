package com.islamnotify.events.domain

import com.islamnotify.calendar.domain.HijriCalendar
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventRemindersTest {
    @Test fun mondayFastingUsesSundayIshaAndCurrentPreference() {
        val sunday = LocalDate.of(2026, 12, 13)
        val id = EventsUtils.MONDAY_REQUEST_CODE_NOTIFICATION_ID
        val enabled = EventReminders.forDate(sunday, 0, EventFlags()).single { it.requestCode == id }

        assertEquals(PrayerTypes.ISHA, enabled.trigger)
        assertTrue(enabled.isToday && enabled.isEnabled)
        assertFalse(EventReminders.forDate(sunday, 0, EventFlags(mondayFasting = false))
            .single { it.requestCode == id }.isEnabled)
        assertFalse(EventReminders.forDate(sunday.plusDays(1), 0, EventFlags())
            .single { it.requestCode == id }.isToday)
    }

    @Test fun hijriAdjustmentCanInvalidateAPreviouslyScheduledReminder() {
        val ramadanEve = HijriCalendar.monthStart(1448, 9, 0).minusDays(1)
        val id = EventsUtils.RAMADAN_REQUEST_CODE_NOTIFICATION_ID

        assertTrue(EventReminders.forDate(ramadanEve, 0, EventFlags()).single { it.requestCode == id }.isToday)
        assertFalse(EventReminders.forDate(ramadanEve, 1, EventFlags()).single { it.requestCode == id }.isToday)
    }
}
