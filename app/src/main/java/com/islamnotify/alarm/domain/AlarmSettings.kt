package com.islamnotify.alarm.domain

/**
 * App-wide alarm settings (Settings → Alarm settings).
 *
 * - [prayerSound], [fixedSound] and [maxSnoozes] only pre-fill NEW alarms: every alarm keeps its
 *   own copy, so changing them never changes an alarm that already exists.
 * - [snoozeMinutes] is the snooze length of every alarm: where the ringing screen starts (it can
 *   still be changed there for that snooze) and the length of an automatic snooze (no answer).
 */
data class AlarmSettings(
    val prayerSound: AlarmSound = AlarmSound.Default,
    val fixedSound: AlarmSound = AlarmSound.Default,
    val maxSnoozes: Int = AlarmDefaults.MAX_SNOOZES,
    val snoozeMinutes: Int = AlarmDefaults.SNOOZE_MINUTES
) {
    fun soundFor(kind: AlarmKind): AlarmSound = when (kind) {
        AlarmKind.PRAYER -> prayerSound
        AlarmKind.FIXED -> fixedSound
    }

    /** Values the pickers can't produce (e.g. from a future version) replaced by the defaults. */
    fun sanitized(): AlarmSettings = copy(
        maxSnoozes = maxSnoozes.takeIf { it in AlarmDefaults.MAX_SNOOZE_OPTIONS } ?: AlarmDefaults.MAX_SNOOZES,
        snoozeMinutes = snoozeMinutes.takeIf { it in AlarmDefaults.SNOOZE_LENGTH_OPTIONS }
            ?: AlarmDefaults.SNOOZE_MINUTES
    )
}
