package com.islamnotify.sounds.data

import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.domain.SoundAlarmAction
import com.islamnotify.sounds.domain.SoundsConfig
import com.islamnotify.sounds.domain.wantsSoundAlarm
import com.islamnotify.sounds.utils.SoundsUtils

/** How a sound alarm is encoded in its Intent: the action string and the prayer-type extra. */
object SoundAlarmIntents {

    fun intentAction(action: SoundAlarmAction): String = when (action) {
        SoundAlarmAction.AZAN -> SoundsUtils.ACTION_AZAN_SOUND
        SoundAlarmAction.IQAMA -> SoundsUtils.ACTION_IQAMA_SOUND
        SoundAlarmAction.NOTIFY -> SoundsUtils.ACTION_NOTIFY_SOUND
    }

    fun actionOf(intentAction: String?): SoundAlarmAction? =
        SoundAlarmAction.entries.firstOrNull { intentAction(it) == intentAction }

    fun prayerTypeOf(extra: String?): PrayerTypes? =
        PrayerTypes.entries.firstOrNull { it.name == extra }

    /**
     * True when a sound alarm that just went off is known to be out of date: its prayer's saved
     * state asks for a different sound (or none). An alarm whose action or prayer can't be read is
     * not stale, so it plays as before.
     */
    fun isStale(intentAction: String?, prayerTypeExtra: String?, config: SoundsConfig): Boolean {
        val action = actionOf(intentAction) ?: return false
        val prayerType = prayerTypeOf(prayerTypeExtra) ?: return false
        return !config.wantsSoundAlarm(action, prayerType)
    }
}
