package com.islamnotify.alarm.domain

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.DayOfWeek

enum class AlarmKind { PRAYER, FIXED }

/**
 * One alarm the user created.
 *
 * - [AlarmKind.PRAYER]: rings [offsetMinutes] relative to [prayer] (negative = before, 0 = at,
 *   positive = after). The clock time changes every day with the prayer.
 * - [AlarmKind.FIXED]: rings at [hour]:[minute] local time.
 *
 * [repeatDays] are the days the alarm actually rings; empty means "once".
 *
 * The last group of fields is working state owned by the scheduler and the ringing service.
 */
data class PrayerAlarm(
    val id: Long = 0,
    val kind: AlarmKind,
    val prayer: PrayerTypes = PrayerTypes.FAJR,
    val offsetMinutes: Int = 0,
    val hour: Int = 0,
    val minute: Int = 0,
    val repeatDays: Set<DayOfWeek> = emptySet(),
    val enabled: Boolean = true,
    /** Empty + ![nameIsCustom] means "show the default name" (the prayer's name for prayer alarms). */
    val name: String = "",
    val nameIsCustom: Boolean = false,
    val sound: AlarmSound = AlarmSound.Default,
    val vibrate: Boolean = true,
    val gentleStart: Boolean = true,
    val maxSnoozes: Int = AlarmDefaults.MAX_SNOOZES,
    /**
     * The last snooze length picked on the ringing screen. No longer read: every snooze now starts
     * at [AlarmSettings.snoozeMinutes]. Kept so the stored data doesn't need a migration.
     */
    val lastSnoozeMinutes: Int = AlarmDefaults.SNOOZE_MINUTES,
    /** Stable prayer-day identity for a skip. Fixed and legacy alarms use skipUntil alone. */
    val skippedPrayerEpochDay: Long? = null,
    val skipUntil: Long? = null,

    // ---- working state ----
    /** The regular (non-snooze) ring handed to Android, epoch millis. */
    val nextRingAt: Long? = null,
    /** The prayer day [nextRingAt] was calculated from (epoch day), for prayer alarms. */
    val nextRingPrayerEpochDay: Long? = null,
    /**
     * The prayer day that last rang (epoch day). Never rung again, so prayer times moving later
     * after a ring (new location, changed adjustment) can't make the same day ring twice.
     */
    val lastRingPrayerEpochDay: Long? = null,
    /** Set while snoozed: when it rings again, epoch millis. */
    val snoozedUntil: Long? = null,
    /** Snoozes used for the current ring (manual and automatic). Reset when the ring ends. */
    val snoozeCount: Int = 0,
    /** Set while ringing: when this ring started, epoch millis. Used to detect a killed process. */
    val ringingSince: Long? = null
) {
    val isRepeating: Boolean get() = repeatDays.isNotEmpty()
}

/** Where the alarm's sound comes from. Stored as a short string, see [encode] / [decode]. */
sealed interface AlarmSound {
    /** The app-wide default ([AlarmDefaults.DEFAULT_SOUND]). */
    data object Default : AlarmSound

    /** One of the app's raw recordings, stored by resource entry name (ids change between builds). */
    data class AppRecording(val entryName: String) : AlarmSound

    /** A phone ringtone/alarm tone picked with the system picker. */
    data class DeviceTone(val uri: String) : AlarmSound

    /**
     * A sound the user added (any audio file, or a phone tone the app may not read later),
     * copied into the app's own sound library. Stored by file name only (see UserSoundLibrary).
     */
    data class UserFile(val fileName: String) : AlarmSound

    fun encode(): String = when (this) {
        Default -> "default"
        is AppRecording -> "raw:$entryName"
        is DeviceTone -> "uri:$uri"
        is UserFile -> "file:$fileName"
    }

    companion object {
        fun decode(value: String?): AlarmSound = when {
            value == null || value == "default" -> Default
            value.startsWith("raw:") -> AppRecording(value.removePrefix("raw:"))
            value.startsWith("uri:") -> DeviceTone(value.removePrefix("uri:"))
            value.startsWith("file:") -> UserFile(value.removePrefix("file:"))
            else -> Default
        }
    }
}

object AlarmDefaults {
    /** How long one ring lasts before it snoozes itself (or ends as missed). */
    const val RING_MINUTES = 5
    const val SNOOZE_MINUTES = 5
    const val SNOOZE_STEP_MINUTES = 5
    const val SNOOZE_MIN_MINUTES = 5
    const val SNOOZE_MAX_MINUTES = 30
    const val MAX_SNOOZES = 3
    val MAX_SNOOZE_OPTIONS = listOf(0, 1, 2, 3, 5)
    /** The snooze lengths the ringing screen can show: 5, 10, … 30 minutes. */
    val SNOOZE_LENGTH_OPTIONS = (SNOOZE_MIN_MINUTES..SNOOZE_MAX_MINUTES step SNOOZE_STEP_MINUTES).toList()
    const val MAX_OFFSET_MINUTES = 180
    const val OFFSET_STEP_MINUTES = 5

    /**
     * The sound used by [AlarmSound.Default]. The phone's default alarm tone for now; switching
     * the default to an azan later is a change to this one value (e.g. AppRecording("azhan_…")).
     */
    val DEFAULT_SOUND: AlarmSound = AlarmSound.DeviceTone(DEVICE_DEFAULT_ALARM_URI)

    /** Settings.System.DEFAULT_ALARM_ALERT_URI as text, to keep this file free of Android types. */
    const val DEVICE_DEFAULT_ALARM_URI = "content://settings/system/alarm_alert"
}

/** The three ready-made alarms. Names are resolved to strings in the UI. */
enum class AlarmPreset(val prayer: PrayerTypes, val offsetMinutes: Int) {
    WAKE_FOR_FAJR(PrayerTypes.FAJR, -10),
    QIYAM_AL_LAYL(PrayerTypes.FAJR, -60),
    BEFORE_FAJR_ENDS(PrayerTypes.SUNRISE, -30)
}
