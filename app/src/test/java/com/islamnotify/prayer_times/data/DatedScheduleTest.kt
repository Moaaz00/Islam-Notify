package com.islamnotify.prayer_times.data

import com.islamnotify.alarm.domain.AlarmTestData.at
import com.islamnotify.alarm.domain.AlarmTestData.day
import com.islamnotify.alarm.domain.AlarmTestData.fajrOf
import com.islamnotify.alarm.domain.AlarmTestData.tuesday
import com.islamnotify.notification.domain.PrayerNotificationCalculator
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.prayer_times.domain.model.nextEvent
import com.islamnotify.prayer_times.util.PrayerUtils.toPrayersEntities
import com.islamnotify.sounds.domain.SoundsConfig
import com.islamnotify.sounds.utils.SoundsUtils.toSoundDataList
import org.junit.Assert.*
import org.junit.Test

class DatedScheduleTest {
    private val tomorrow = tuesday.plusDays(1)
    private val days = listOf(day(tuesday.minusDays(1)), day(tuesday), day(tomorrow))

    @Test
    fun tomorrowUsesItsOwnFajrInCountdownAndTable() {
        val result = PrayerNotificationCalculator.compute(
            days, PrayerNotificationCalculator.TABLE_TYPES, at(tuesday, "23:30")
        )!!
        val home = PrayerTimes(day(tuesday), days).toPrayersEntities().nextEvent(
            PrayerNotificationCalculator.TABLE_TYPES, at(tuesday, "23:30").toInstant().toEpochMilli()
        )
        assertEquals(fajrOf(tomorrow), result.hero.dateTime)
        assertEquals(result.hero.millis, home.millis)
        assertEquals(fajrOf(tomorrow).format(PrayerTimes.HH_MM), home.time)
        assertEquals(fajrOf(tomorrow), result.rows.first().dateTime)
        assertNotEquals(fajrOf(tuesday).plusDays(1), result.hero.dateTime)
    }

    @Test
    fun lastThirdSelectsTheNextOccurrenceAcrossMidnight() {
        val prayers = PrayerTimes(day(tuesday), days).toPrayersEntities()
        fun nextNightAt(time: String) = prayers.toSoundDataList(
            SoundsConfig(), at(tuesday, time).toInstant().toEpochMilli()
        ).single { it.prayerType == PrayerTypes.LAST_THIRD }.millis
        assertEquals(at(tuesday, "01:30").toInstant().toEpochMilli(), nextNightAt("00:15"))
        assertEquals(at(tomorrow, "01:30").toInstant().toEpochMilli(), nextNightAt("02:00"))
    }

    @Test
    fun fridayIqamaRuleUsesPrayerDayEvenWhenSchedulingOnThursday() {
        val thursday = tuesday.plusDays(2)
        val friday = thursday.plusDays(1)
        val prayers = PrayerTimes(day(thursday), listOf(day(thursday), day(friday))).toPrayersEntities()
        val now = at(thursday, "13:00").toInstant().toEpochMilli()
        val iqama = prayers.toSoundDataList(SoundsConfig(isIqamaEnabled = true), now)
            .single { it.prayerType == PrayerTypes.IQAMA_ZUHR }
        assertTrue(iqama.millis < now)
    }

    @Test
    fun afterMidnightIshaBelongsToThePreviousPrayerDay() {
        val previous = day(tuesday.minusDays(1))
        val late = at(tuesday, "00:20")
        val overnight = previous.copy(times = previous.times + (PrayerTypes.ISHA to late))
        val window = listOf(overnight, day(tuesday), day(tomorrow))
        val now = at(tuesday, "00:05").toInstant().toEpochMilli()
        val home = PrayerTimes(day(tuesday), window).toPrayersEntities()
        val event = home.nextEvent(listOf(PrayerTypes.FAJR, PrayerTypes.ISHA), now)
        assertEquals(PrayerTypes.ISHA, event.type)
        assertEquals("00:20", event.time)
        assertEquals(event.millis, home.toSoundDataList(SoundsConfig(), now).single { it.prayerType == PrayerTypes.ISHA }.millis)
    }
}
