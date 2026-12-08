package com.islamnotify.athkar.domain.model

/** The two reminders from the user's note: morning (after Fajr) and evening (after Asr). */
enum class ReminderKind(val listKey: String, val anchor: AthkarPrayer) {
    MORNING(BuiltInListKeys.MORNING, AthkarPrayer.FAJR),
    EVENING(BuiltInListKeys.EVENING, AthkarPrayer.ASR)
}

enum class ReminderMode { AFTER_PRAYER, FIXED }

data class ReminderSetting(
    val enabled: Boolean,
    val mode: ReminderMode,
    /** Minutes after the anchor prayer, for [ReminderMode.AFTER_PRAYER]. */
    val offsetMinutes: Int,
    /** Minutes since midnight, for [ReminderMode.FIXED]. */
    val fixedMinuteOfDay: Int
) {
    companion object {
        const val MAX_OFFSET = 120
        fun default(kind: ReminderKind) = ReminderSetting(
            enabled = false,
            mode = ReminderMode.AFTER_PRAYER,
            offsetMinutes = 20,
            fixedMinuteOfDay = when (kind) {
                ReminderKind.MORNING -> 6 * 60
                ReminderKind.EVENING -> 16 * 60 + 30
            }
        )
    }
}

data class AthkarSettings(
    val vibrate: Boolean = true,
    /** Show the English meaning under the dhikr text (both UI languages). */
    val showTranslation: Boolean = true,
    /** Multiplier for the dhikr text on the reading page. */
    val textScale: Float = 1f,
    /** True once the first-use "tap anywhere to count" hint has been seen. */
    val hintSeen: Boolean = false,
    val morning: ReminderSetting = ReminderSetting.default(ReminderKind.MORNING),
    val evening: ReminderSetting = ReminderSetting.default(ReminderKind.EVENING)
) {
    fun reminder(kind: ReminderKind) = when (kind) {
        ReminderKind.MORNING -> morning
        ReminderKind.EVENING -> evening
    }

    companion object {
        const val MIN_TEXT_SCALE = 0.8f
        const val MAX_TEXT_SCALE = 1.6f
    }
}
