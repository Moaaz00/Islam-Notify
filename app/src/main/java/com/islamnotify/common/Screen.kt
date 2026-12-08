package com.islamnotify.common

import androidx.annotation.Keep
import kotlinx.serialization.Serializable

object Screen {
    @Keep @Serializable object Main
    @Keep @Serializable data object Settings

    // ===== Prayer Alarms =====
    /** The Alarms tab. */
    @Keep @Serializable data object Alarms

    /**
     * Add / edit an alarm. [id] 0 = new alarm of [kind] ("PRAYER" or "FIXED"), optionally
     * pre-filled from a quick-start [preset] (an AlarmPreset name).
     */
    @Keep @Serializable data class AlarmEdit(
        val id: Long = 0,
        val kind: String = "PRAYER",
        val preset: String? = null
    )

    // ===== Calendar =====
    @Keep @Serializable data object Calendar
}