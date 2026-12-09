package com.islamnotify.warnings.domain

/** Everything [StatusRules] decides from. Plain values, so the rules run on the JVM. */
data class StatusInputs(
    val now: Long,
    /** Build.VERSION.SDK_INT. */
    val sdkInt: Int,
    val device: DeviceStatus,
    val features: FeatureState,
    /** A location is saved (automatic or chosen), so prayer times can be calculated. */
    val hasLocation: Boolean,
    /** Set only when the saved location is in automatic mode; null for a chosen city or none. */
    val automaticLocation: AutomaticLocation?,
    /** The current battery-delay episode from the delivery log, or null. */
    val measuredDelays: MeasuredDelays?,
    /** Home cards the user closed: problem key to the time (epoch millis) they may show again. */
    val homeHidden: Map<String, Long>
)

/**
 * What Android reports right now. Raw values: an API that doesn't exist on this Android version
 * reports "allowed" / "not restricted"; [StatusRules] applies the version rules.
 */
data class DeviceStatus(
    /** POST_NOTIFICATIONS granted (true before Android 13). */
    val notificationPermissionGranted: Boolean,
    /** The app's notifications are not blocked in the system settings. */
    val appNotificationsEnabled: Boolean,
    /** The alarm ringing channel exists and is switched off. */
    val alarmChannelBlocked: Boolean,
    /** AlarmManager.canScheduleExactAlarms (true before Android 12). */
    val canScheduleExactAlarms: Boolean,
    /** NotificationManager.canUseFullScreenIntent (true before Android 14). */
    val canUseFullScreenIntent: Boolean,
    val alarmVolume: Int,
    /** ActivityManager.isBackgroundRestricted (false before Android 9). */
    val backgroundRestricted: Boolean,
    /** In the restricted app standby bucket (false before Android 11). */
    val standbyBucketRestricted: Boolean
)

/** Which of the app's alerts the user has turned on. */
data class FeatureState(
    val alwaysOnNotification: Boolean,
    /** At least one Azan, Iqama or short sound would be scheduled. */
    val prayerSounds: Boolean,
    val eventReminders: Boolean,
    val athkarReminders: Boolean,
    /** At least one alarm is switched on. */
    val alarms: Boolean,
    /** At least one prayer (not fixed-time) alarm is switched on. */
    val prayerAlarms: Boolean
) {
    /** Every one of these posts notifications and depends on alerts arriving on time. */
    val anyOn: Boolean
        get() = alwaysOnNotification || prayerSounds || eventReminders || athkarReminders || alarms
}

/** The saved location in automatic mode. */
data class AutomaticLocation(
    /** Location access is denied or the phone's location is off, so it can't update. */
    val accessProblem: Boolean,
    /** When the place was last saved (epoch millis). */
    val updatedAt: Long,
    val placeName: String?
)

/** A battery-delay episode: started at [episodeStart], last counted delay at [lastDelayAt]. */
data class MeasuredDelays(val episodeStart: Long, val lastDelayAt: Long)
