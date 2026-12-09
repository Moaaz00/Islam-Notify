package com.islamnotify.warnings.domain

import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.warnings.domain.StatusProblem.AlarmVolumeOff
import com.islamnotify.warnings.domain.StatusProblem.AlarmsCantRing
import com.islamnotify.warnings.domain.StatusProblem.AlarmsNeedLocation
import com.islamnotify.warnings.domain.StatusProblem.BatteryDelays
import com.islamnotify.warnings.domain.StatusProblem.ExactTimingOff
import com.islamnotify.warnings.domain.StatusProblem.FullScreenOff
import com.islamnotify.warnings.domain.StatusProblem.LocationNotUpdating
import com.islamnotify.warnings.domain.StatusProblem.NotificationsOff

/**
 * The single decision on every warning (Plan 2 §7): a problem is reported only when its condition
 * is true now and it affects something the user has turned on. Pure, so it is unit-tested.
 */
object StatusRules {

    const val DAY_MS = 24 * 60 * 60_000L

    /** An automatic location older than this, that can't update, is "not updating". */
    const val LOCATION_STALE_MS = DAY_MS

    /** A measured battery episode ends this long after its last counted delay. */
    const val BATTERY_CLEAR_MS = 14 * DAY_MS

    /** How long "×" hides a home card. Other problems can't be hidden. */
    fun hideDurationMs(problem: StatusProblem): Long? = when (problem) {
        NotificationsOff -> 7 * DAY_MS
        is BatteryDelays -> 30 * DAY_MS
        else -> null
    }

    /** Android blocks the app's notifications (permission on 13+, or the app switched off). */
    fun notificationsBlocked(sdkInt: Int, device: DeviceStatus): Boolean =
        (sdkInt >= 33 && !device.notificationPermissionGranted) || !device.appNotificationsEnabled

    fun evaluate(inputs: StatusInputs): StatusReport {
        val now = inputs.now
        val sdk = inputs.sdkInt
        val device = inputs.device
        val features = inputs.features
        val blocked = notificationsBlocked(sdk, device)

        val notificationsOff = blocked && features.anyOn
        val measured = inputs.measuredDelays?.takeIf { now < it.lastDelayAt + BATTERY_CLEAR_MS }
        val battery: BatteryDelays? = when {
            !features.anyOn -> null
            (sdk >= 28 && device.backgroundRestricted) || (sdk >= 30 && device.standbyBucketRestricted) ->
                BatteryDelays.Restricted
            measured != null -> BatteryDelays.Measured(measured.episodeStart)
            else -> null
        }
        // Android 13+ holds USE_EXACT_ALARM, which the user can't revoke.
        val exactOff = sdk in 31..32 && !device.canScheduleExactAlarms
        val fullScreenOff = sdk >= 34 && !device.canUseFullScreenIntent
        // A chosen city never updates by itself, so only automatic mode can be "not updating".
        val stuckLocation = inputs.location
            ?.takeIf { it.mode == LocationMode.AUTOMATIC && inputs.locationAccessProblem }
        val locationNotUpdating = stuckLocation
            ?.takeIf { now - it.updatedAt > LOCATION_STALE_MS }
            ?.let { LocationNotUpdating(it) }

        val home = sorted(
            NotificationsOff.takeIf { notificationsOff },
            battery
        )
        val settings = sorted(
            NotificationsOff.takeIf { notificationsOff },
            battery,
            ExactTimingOff.takeIf { exactOff && (features.prayerSounds || features.alarms) },
            locationNotUpdating
        )
        val alarmsTab = if (!features.alarms) emptyList() else sorted(
            AlarmsCantRing.takeIf { blocked || device.alarmChannelBlocked },
            AlarmVolumeOff.takeIf { device.alarmVolume == 0 },
            ExactTimingOff.takeIf { exactOff },
            AlarmsNeedLocation.takeIf { features.prayerAlarms && inputs.location == null },
            FullScreenOff.takeIf { fullScreenOff }
        )

        val homeKeys = home.mapTo(HashSet()) { it.key }
        val activeHides = inputs.homeHidden.filter { (key, until) -> key in homeKeys && now < until }
        val homeCard = home.firstOrNull { it.key !in activeHides }

        val recheckAt = listOfNotNull(
            // When a location that can't update becomes a day old.
            stuckLocation?.takeIf { locationNotUpdating == null }
                ?.let { it.updatedAt + LOCATION_STALE_MS + 1 },
            // When the battery episode ends.
            measured?.takeIf { battery is BatteryDelays.Measured }?.let { it.lastDelayAt + BATTERY_CLEAR_MS },
            activeHides.values.minOrNull()
        ).minOrNull()

        return StatusReport(
            home = home,
            homeCard = homeCard,
            settings = settings,
            alarmsTab = alarmsTab,
            locationNotUpdating = locationNotUpdating,
            staleHides = inputs.homeHidden.keys - activeHides.keys,
            recheckAt = recheckAt
        )
    }

    private fun sorted(vararg problems: StatusProblem?): List<StatusProblem> =
        problems.filterNotNull().sortedBy { it.severity }
}

/** The outcome of one [StatusRules.evaluate]. Lists are most serious first. */
data class StatusReport(
    /** Problems the home card may show, hidden ones included. */
    val home: List<StatusProblem>,
    /** The home card: the most serious problem the user hasn't hidden. */
    val homeCard: StatusProblem?,
    val settings: List<StatusProblem>,
    val alarmsTab: List<StatusProblem>,
    /** For the home location chip. */
    val locationNotUpdating: LocationNotUpdating?,
    /** Hidden keys to forget: the problem went away or changed, or the hiding expired. */
    val staleHides: Set<String>,
    /** When the outcome changes by itself with time (epoch millis), or null. */
    val recheckAt: Long?
) {
    fun card(surface: StatusSurface): StatusProblem? = when (surface) {
        StatusSurface.HOME -> homeCard
        StatusSurface.SETTINGS -> settings.firstOrNull()
        StatusSurface.ALARMS_TAB -> alarmsTab.firstOrNull()
    }

    companion object {
        val EMPTY = StatusReport(emptyList(), null, emptyList(), emptyList(), null, emptySet(), null)
    }
}
