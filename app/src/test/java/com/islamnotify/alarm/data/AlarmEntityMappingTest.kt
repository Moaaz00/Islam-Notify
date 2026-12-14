package com.islamnotify.alarm.data

import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek

class AlarmEntityMappingTest {

    @Test
    fun `weekday bits round-trip`() {
        val days = setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
        assertEquals(days, days.toBits().toDays())
        assertEquals(0, emptySet<DayOfWeek>().toBits())
        assertEquals(DayOfWeek.values().toSet(), DayOfWeek.values().toSet().toBits().toDays())
    }

    @Test
    fun `sounds round-trip and unknown values fall back to default`() {
        listOf(
            AlarmSound.Default,
            AlarmSound.AppRecording("azhan_alminshawy"),
            AlarmSound.DeviceTone("content://media/internal/audio/media/12"),
            AlarmSound.UserFile("lq3k2x_My recitation.mp3")
        ).forEach { assertEquals(it, AlarmSound.decode(it.encode())) }
        assertEquals(AlarmSound.Default, AlarmSound.decode("garbage"))
        assertEquals(AlarmSound.Default, AlarmSound.decode(null))
    }

    @Test
    fun `alarm round-trips through the entity`() {
        val alarm = PrayerAlarm(
            id = 7, kind = AlarmKind.PRAYER, prayer = PrayerTypes.IQAMA_ISHA, offsetMinutes = -15,
            repeatDays = setOf(DayOfWeek.THURSDAY), enabled = false, name = "Witr", nameIsCustom = true,
            sound = AlarmSound.AppRecording("iqama_alhusary"), vibrate = false, gentleStart = false,
            maxSnoozes = 5, lastSnoozeMinutes = 15, skippedPrayerEpochDay = 100L, skipUntil = 1L, nextRingAt = 2L,
            nextRingPrayerEpochDay = 3L, lastRingPrayerEpochDay = 6L, snoozedUntil = 4L,
            snoozeCount = 2, ringingSince = 5L
        )
        assertEquals(alarm, alarm.toEntity().toDomain())
    }

    @Test
    fun `unknown stored enums fall back safely`() {
        val entity = PrayerAlarm(kind = AlarmKind.FIXED).toEntity().copy(kind = "NOPE", prayer = "NOPE")
        val back = entity.toDomain()
        assertEquals(AlarmKind.PRAYER, back.kind)
        assertEquals(PrayerTypes.FAJR, back.prayer)
    }
}
