package com.islamnotify.warnings.domain

import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.warnings.domain.StatusProblem.AlarmVolumeOff
import com.islamnotify.warnings.domain.StatusProblem.AlarmsCantRing
import com.islamnotify.warnings.domain.StatusProblem.AlarmsNeedLocation
import com.islamnotify.warnings.domain.StatusProblem.BatteryDelays
import com.islamnotify.warnings.domain.StatusProblem.ExactTimingOff
import com.islamnotify.warnings.domain.StatusProblem.FullScreenOff
import com.islamnotify.warnings.domain.StatusProblem.LocationNotUpdating
import com.islamnotify.warnings.domain.StatusProblem.NotificationsOff
import com.islamnotify.warnings.domain.StatusRules.DAY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusRulesTest {

    private val now = 1_800_000_000_000L

    private val healthy = DeviceStatus(
        notificationPermissionGranted = true,
        appNotificationsEnabled = true,
        alarmChannelBlocked = false,
        canScheduleExactAlarms = true,
        canUseFullScreenIntent = true,
        alarmVolume = 5,
        backgroundRestricted = false,
        standbyBucketRestricted = false
    )

    private val allOn = FeatureState(
        alwaysOnNotification = true,
        prayerSounds = true,
        eventReminders = true,
        athkarReminders = true,
        alarms = true,
        prayerAlarms = true
    )

    private val allOff = FeatureState(false, false, false, false, false, false)

    private fun automatic(updatedAt: Long, name: String? = "Cairo") =
        SavedLocation(30.04, 31.24, name, "EG", updatedAt, LocationMode.AUTOMATIC)

    // Chosen long ago: a chosen city never counts as "not updating".
    private val chosenCity = SavedLocation(30.04, 31.24, "Cairo", "EG", now - 100 * DAY_MS, LocationMode.CHOSEN_CITY)

    private fun inputs(
        sdk: Int = 34,
        device: DeviceStatus = healthy,
        features: FeatureState = allOn,
        location: SavedLocation? = chosenCity,
        accessProblem: Boolean = false,
        measuredDelays: MeasuredDelays? = null,
        hidden: Map<String, Long> = emptyMap(),
        at: Long = now
    ) = StatusInputs(at, sdk, device, features, location, accessProblem, measuredDelays, hidden)

    private fun evaluate(
        sdk: Int = 34,
        device: DeviceStatus = healthy,
        features: FeatureState = allOn,
        location: SavedLocation? = chosenCity,
        accessProblem: Boolean = false,
        measuredDelays: MeasuredDelays? = null,
        hidden: Map<String, Long> = emptyMap(),
        at: Long = now
    ) = StatusRules.evaluate(inputs(sdk, device, features, location, accessProblem, measuredDelays, hidden, at))

    // ------------------------------------------------------------------ nothing wrong

    @Test
    fun healthyPhone_showsNothingAnywhere() {
        for (sdk in 24..37) {
            val report = evaluate(sdk = sdk)
            assertEquals(StatusReport.EMPTY, report)
        }
    }

    // ------------------------------------------------------------------ notifications

    @Test
    fun permissionDeniedOnAndroid13_isNotificationsOff() {
        val report = evaluate(sdk = 33, device = healthy.copy(notificationPermissionGranted = false))
        assertEquals(listOf(NotificationsOff), report.home)
        assertEquals(NotificationsOff, report.card(StatusSurface.HOME))
        assertEquals(NotificationsOff, report.card(StatusSurface.SETTINGS))
        assertEquals(AlarmsCantRing, report.card(StatusSurface.ALARMS_TAB))
    }

    @Test
    fun permissionValueIgnoredBeforeAndroid13() {
        val report = evaluate(sdk = 32, device = healthy.copy(notificationPermissionGranted = false))
        assertEquals(StatusReport.EMPTY, report)
    }

    @Test
    fun appNotificationsBlocked_onAnyVersion() {
        for (sdk in listOf(24, 26, 32, 36)) {
            val report = evaluate(sdk = sdk, device = healthy.copy(appNotificationsEnabled = false))
            assertEquals(NotificationsOff, report.card(StatusSurface.SETTINGS))
        }
    }

    @Test
    fun notificationsOff_onlyWhenSomeFeatureIsOn() {
        val blocked = healthy.copy(appNotificationsEnabled = false)
        assertEquals(StatusReport.EMPTY, evaluate(device = blocked, features = allOff))
        // Only the always-on notification switch on: still a problem (the switch looks on but does nothing).
        val onlyNotification = allOff.copy(alwaysOnNotification = true)
        assertEquals(NotificationsOff, evaluate(device = blocked, features = onlyNotification).card(StatusSurface.SETTINGS))
        for (feature in listOf(
            allOff.copy(prayerSounds = true),
            allOff.copy(eventReminders = true),
            allOff.copy(athkarReminders = true),
            allOff.copy(alarms = true)
        )) {
            assertEquals(NotificationsOff, evaluate(device = blocked, features = feature).card(StatusSurface.HOME))
        }
    }

    @Test
    fun ringingChannelOff_onlyOnTheAlarmsTab() {
        val report = evaluate(device = healthy.copy(alarmChannelBlocked = true))
        assertEquals(AlarmsCantRing, report.card(StatusSurface.ALARMS_TAB))
        assertNull(report.card(StatusSurface.HOME))
        assertNull(report.card(StatusSurface.SETTINGS))
    }

    // ------------------------------------------------------------------ Alarms tab

    @Test
    fun alarmsTab_showsNothingWithoutAnAlarmOn() {
        val broken = healthy.copy(
            appNotificationsEnabled = false, alarmChannelBlocked = true, canScheduleExactAlarms = false,
            canUseFullScreenIntent = false, alarmVolume = 0
        )
        val report = evaluate(sdk = 34, device = broken, features = allOn.copy(alarms = false, prayerAlarms = false), location = null)
        assertTrue(report.alarmsTab.isEmpty())
    }

    @Test
    fun alarmVolumeZero_withAnAlarmOn() {
        assertEquals(AlarmVolumeOff, evaluate(device = healthy.copy(alarmVolume = 0)).card(StatusSurface.ALARMS_TAB))
    }

    @Test
    fun noLocation_onlyForAPrayerAlarmThatIsOn() {
        assertEquals(AlarmsNeedLocation, evaluate(location = null).card(StatusSurface.ALARMS_TAB))
        val fixedOnly = allOn.copy(prayerAlarms = false)
        assertNull(evaluate(location = null, features = fixedOnly).card(StatusSurface.ALARMS_TAB))
    }

    @Test
    fun fullScreen_onlyOnAndroid14AndLater() {
        val off = healthy.copy(canUseFullScreenIntent = false)
        assertNull(evaluate(sdk = 33, device = off).card(StatusSurface.ALARMS_TAB))
        assertEquals(FullScreenOff, evaluate(sdk = 34, device = off).card(StatusSurface.ALARMS_TAB))
        assertEquals(FullScreenOff, evaluate(sdk = 36, device = off).card(StatusSurface.ALARMS_TAB))
        // Never on Home or Settings.
        val report = evaluate(sdk = 34, device = off)
        assertNull(report.card(StatusSurface.HOME))
        assertNull(report.card(StatusSurface.SETTINGS))
    }

    // ------------------------------------------------------------------ exact timing

    @Test
    fun exactTiming_onlyOnAndroid12And12L() {
        val off = healthy.copy(canScheduleExactAlarms = false)
        for (sdk in listOf(24, 30, 33, 34, 36)) {
            assertEquals("sdk $sdk", StatusReport.EMPTY, evaluate(sdk = sdk, device = off))
        }
        for (sdk in 31..32) {
            val report = evaluate(sdk = sdk, device = off)
            assertEquals(ExactTimingOff, report.card(StatusSurface.SETTINGS))
            assertEquals(ExactTimingOff, report.card(StatusSurface.ALARMS_TAB))
            assertNull(report.card(StatusSurface.HOME))
        }
    }

    @Test
    fun exactTiming_onlyWhenSoundsOrAlarmsAreOn() {
        val off = healthy.copy(canScheduleExactAlarms = false)
        val remindersOnly = allOff.copy(eventReminders = true, athkarReminders = true, alwaysOnNotification = true)
        assertNull(evaluate(sdk = 31, device = off, features = remindersOnly).card(StatusSurface.SETTINGS))

        val soundsOnly = allOff.copy(prayerSounds = true)
        val report = evaluate(sdk = 31, device = off, features = soundsOnly)
        assertEquals(ExactTimingOff, report.card(StatusSurface.SETTINGS))
        assertNull(report.card(StatusSurface.ALARMS_TAB)) // no alarm on

        val alarmsOnly = allOff.copy(alarms = true)
        assertEquals(ExactTimingOff, evaluate(sdk = 32, device = off, features = alarmsOnly).card(StatusSurface.SETTINGS))
    }

    // ------------------------------------------------------------------ battery

    @Test
    fun backgroundRestricted_fromAndroid9() {
        val restricted = healthy.copy(backgroundRestricted = true)
        assertEquals(StatusReport.EMPTY, evaluate(sdk = 27, device = restricted))
        val report = evaluate(sdk = 28, device = restricted)
        assertEquals(BatteryDelays.Restricted, report.card(StatusSurface.HOME))
        assertEquals(BatteryDelays.Restricted, report.card(StatusSurface.SETTINGS))
        assertTrue(report.alarmsTab.isEmpty())
    }

    @Test
    fun restrictedBucket_fromAndroid11() {
        val bucket = healthy.copy(standbyBucketRestricted = true)
        assertEquals(StatusReport.EMPTY, evaluate(sdk = 29, device = bucket))
        assertEquals(BatteryDelays.Restricted, evaluate(sdk = 30, device = bucket).card(StatusSurface.HOME))
    }

    @Test
    fun battery_onlyWhenSomethingIsOn() {
        val restricted = healthy.copy(backgroundRestricted = true)
        assertEquals(StatusReport.EMPTY, evaluate(device = restricted, features = allOff))
        val delays = MeasuredDelays(episodeStart = now - 3 * DAY_MS, lastDelayAt = now - DAY_MS)
        assertEquals(StatusReport.EMPTY, evaluate(measuredDelays = delays, features = allOff))
    }

    @Test
    fun measuredDelays_showUntil14DaysAfterTheLastDelay() {
        val delays = MeasuredDelays(episodeStart = now - 20 * DAY_MS, lastDelayAt = now - 13 * DAY_MS)
        val report = evaluate(measuredDelays = delays)
        assertEquals(BatteryDelays.Measured(delays.episodeStart), report.card(StatusSurface.HOME))
        assertEquals(delays.lastDelayAt + 14 * DAY_MS, report.recheckAt)

        val ended = evaluate(measuredDelays = delays, at = delays.lastDelayAt + 14 * DAY_MS)
        assertEquals(StatusReport.EMPTY, ended)
    }

    @Test
    fun restrictedOutranksMeasured() {
        val delays = MeasuredDelays(episodeStart = now - DAY_MS, lastDelayAt = now - DAY_MS)
        val report = evaluate(device = healthy.copy(backgroundRestricted = true), measuredDelays = delays)
        assertEquals(listOf<StatusProblem>(BatteryDelays.Restricted), report.home)
    }

    // ------------------------------------------------------------------ location

    @Test
    fun location_notUpdatingAfterADayWithoutAccess() {
        val place = automatic(updatedAt = now - DAY_MS - 1)
        val report = evaluate(location = place, accessProblem = true)
        val expected = LocationNotUpdating(place)
        assertEquals(expected, report.locationNotUpdating)
        assertEquals(expected, report.card(StatusSurface.SETTINGS))
        assertNull(report.card(StatusSurface.HOME))
        assertTrue(report.alarmsTab.isEmpty())
    }

    @Test
    fun location_youngerThanADay_recheckedWhenItTurnsADayOld() {
        val place = automatic(updatedAt = now - DAY_MS + 60_000, name = null)
        val report = evaluate(location = place, accessProblem = true)
        assertNull(report.locationNotUpdating)
        assertEquals(place.updatedAt + DAY_MS + 1, report.recheckAt)
        // Exactly a day old is not yet "older than 24 h".
        assertNull(evaluate(location = place, accessProblem = true, at = place.updatedAt + DAY_MS).locationNotUpdating)
        assertTrue(evaluate(location = place, accessProblem = true, at = place.updatedAt + DAY_MS + 1).locationNotUpdating != null)
    }

    @Test
    fun location_canStillUpdate_orChosenCity_isNoProblem() {
        val old = now - 10 * DAY_MS
        assertEquals(StatusReport.EMPTY, evaluate(location = automatic(updatedAt = old), accessProblem = false))
        // A chosen city never updates by itself, even with location access off.
        assertEquals(StatusReport.EMPTY, evaluate(location = chosenCity, accessProblem = true))
        // No location at all is the Alarms tab's problem, not "not updating".
        assertNull(evaluate(location = null, accessProblem = true).locationNotUpdating)
    }

    // ------------------------------------------------------------------ order

    @Test
    fun severityOrder_onEverySurface() {
        val broken = healthy.copy(
            appNotificationsEnabled = false, canScheduleExactAlarms = false, canUseFullScreenIntent = false,
            alarmVolume = 0, backgroundRestricted = true
        )
        val place = automatic(updatedAt = now - 2 * DAY_MS)
        // Exact timing exists only on 31/32 and the lock-screen problem only on 34+: two phones.
        val android12 = evaluate(sdk = 31, device = broken, location = place, accessProblem = true)
        assertEquals(
            listOf(NotificationsOff, BatteryDelays.Restricted, ExactTimingOff, LocationNotUpdating(place)),
            android12.settings
        )
        assertEquals(listOf(NotificationsOff, BatteryDelays.Restricted), android12.home)
        assertEquals(listOf(AlarmsCantRing, AlarmVolumeOff, ExactTimingOff), android12.alarmsTab)
        assertEquals(
            listOf(AlarmsCantRing, AlarmVolumeOff, ExactTimingOff, AlarmsNeedLocation),
            evaluate(sdk = 31, device = broken, location = null).alarmsTab
        )

        val android14 = evaluate(sdk = 34, device = broken, location = null)
        assertEquals(listOf(AlarmsCantRing, AlarmVolumeOff, AlarmsNeedLocation, FullScreenOff), android14.alarmsTab)
    }

    // ------------------------------------------------------------------ hiding home cards

    @Test
    fun hiddenTopProblem_homeShowsTheNextOne_settingsStillShowsIt() {
        val device = healthy.copy(appNotificationsEnabled = false, backgroundRestricted = true)
        val hidden = mapOf(NotificationsOff.key to now + DAY_MS)
        val report = evaluate(device = device, hidden = hidden)
        assertEquals(BatteryDelays.Restricted, report.card(StatusSurface.HOME))
        assertEquals(NotificationsOff, report.card(StatusSurface.SETTINGS))
        assertEquals(now + DAY_MS, report.recheckAt)
        assertTrue(report.staleHides.isEmpty())
    }

    @Test
    fun everythingHidden_homeShowsNothing() {
        val device = healthy.copy(appNotificationsEnabled = false)
        val report = evaluate(device = device, hidden = mapOf(NotificationsOff.key to now + DAY_MS))
        assertNull(report.card(StatusSurface.HOME))
        assertEquals(listOf(NotificationsOff), report.home)
    }

    @Test
    fun expiredHide_showsAgainAndIsForgotten() {
        val device = healthy.copy(appNotificationsEnabled = false)
        val report = evaluate(device = device, hidden = mapOf(NotificationsOff.key to now))
        assertEquals(NotificationsOff, report.card(StatusSurface.HOME))
        assertEquals(setOf(NotificationsOff.key), report.staleHides)
    }

    @Test
    fun hideOfAProblemThatWentAway_isForgotten() {
        val report = evaluate(hidden = mapOf(NotificationsOff.key to now + 5 * DAY_MS))
        assertNull(report.card(StatusSurface.HOME))
        assertEquals(setOf(NotificationsOff.key), report.staleHides)
        assertNull(report.recheckAt)
    }

    @Test
    fun newBatteryEpisode_isANewProblem() {
        val old = BatteryDelays.Measured(episodeStart = now - 40 * DAY_MS)
        val delays = MeasuredDelays(episodeStart = now - 2 * DAY_MS, lastDelayAt = now - DAY_MS)
        val report = evaluate(measuredDelays = delays, hidden = mapOf(old.key to now + 10 * DAY_MS))
        assertEquals(BatteryDelays.Measured(delays.episodeStart), report.card(StatusSurface.HOME))
        assertEquals(setOf(old.key), report.staleHides)
    }

    @Test
    fun hideDurations() {
        assertEquals(7 * DAY_MS, StatusRules.hideDurationMs(NotificationsOff))
        assertEquals(30 * DAY_MS, StatusRules.hideDurationMs(BatteryDelays.Restricted))
        assertEquals(30 * DAY_MS, StatusRules.hideDurationMs(BatteryDelays.Measured(1L)))
        for (problem in listOf(
            AlarmsCantRing, AlarmVolumeOff, ExactTimingOff, AlarmsNeedLocation, FullScreenOff,
            LocationNotUpdating(automatic(updatedAt = 1L))
        )) {
            assertNull(StatusRules.hideDurationMs(problem))
        }
    }

    @Test
    fun recheckAt_isTheEarliestBoundary() {
        val place = automatic(updatedAt = now - DAY_MS + 3_600_000)
        val delays = MeasuredDelays(episodeStart = now - 2 * DAY_MS, lastDelayAt = now - 13 * DAY_MS)
        val hidden = mapOf(BatteryDelays.Measured(delays.episodeStart).key to now + 2 * DAY_MS)
        val report = evaluate(location = place, accessProblem = true, measuredDelays = delays, hidden = hidden)
        assertEquals(place.updatedAt + DAY_MS + 1, report.recheckAt)
    }
}
