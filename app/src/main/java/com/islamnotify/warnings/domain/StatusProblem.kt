package com.islamnotify.warnings.domain

import com.islamnotify.location.domain.model.SavedLocation

/**
 * Something that stops the app's alerts from working as the user set them up. Only reported while
 * it is true now and affects something the user has turned on (see [StatusRules]).
 *
 * [severity]: lower is more serious. Every place shows its most serious problem only.
 */
sealed interface StatusProblem {

    /**
     * Identity of the problem. A card hidden on the home screen shows again as soon as the problem
     * goes away or changes, which a different key expresses (a new battery episode, for example).
     */
    val key: String
    val severity: Int

    /** Android 13+ permission denied, or the app's notifications blocked. Home and Settings. */
    data object NotificationsOff : StatusProblem {
        override val key = "notifications_off"
        override val severity = 0
    }

    /** The Alarms tab's notifications problem: also counts the alarm ringing channel switched off. */
    data object AlarmsCantRing : StatusProblem {
        override val key = "alarms_cant_ring"
        override val severity = 0
    }

    /** The alarm volume is at zero while an alarm is on. Alarms tab. */
    data object AlarmVolumeOff : StatusProblem {
        override val key = "alarm_volume_off"
        override val severity = 1
    }

    /** Battery saving delays alerts. Home and Settings. */
    sealed interface BatteryDelays : StatusProblem {
        /** Android says so: "Restricted" battery use, or the restricted standby bucket. */
        data object Restricted : BatteryDelays {
            override val key = "battery_restricted"
            override val severity = 2
        }

        /** Measured from the delivery log; [episodeStart] tells one episode from the next. */
        data class Measured(val episodeStart: Long) : BatteryDelays {
            override val key get() = "battery_measured_$episodeStart"
            override val severity get() = 2
        }
    }

    /** Android 12/12L only: "Alarms & reminders" turned off. Settings and Alarms tab. */
    data object ExactTimingOff : StatusProblem {
        override val key = "exact_timing_off"
        override val severity = 3
    }

    /**
     * Automatic location can't update (access removed or location off) and the saved place is
     * older than a day. Settings card and the home location chip.
     */
    data class LocationNotUpdating(val location: SavedLocation) : StatusProblem {
        /** When it last updated (epoch millis). */
        val since: Long get() = location.updatedAt

        override val key get() = "location_not_updating"
        override val severity get() = 4
    }

    /** A prayer alarm is on but no location is saved, so it can't be scheduled. Alarms tab. */
    data object AlarmsNeedLocation : StatusProblem {
        override val key = "alarms_need_location"
        override val severity = 4
    }

    /** Android 14+: alarms can't take over the lock screen. Alarms tab. */
    data object FullScreenOff : StatusProblem {
        override val key = "full_screen_off"
        override val severity = 5
    }
}

/** The places that show a status card. */
enum class StatusSurface { HOME, SETTINGS, ALARMS_TAB }
