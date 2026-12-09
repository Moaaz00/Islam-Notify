package com.islamnotify.athkar.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.islamnotify.athkar.data.AthkarDataStore
import com.islamnotify.athkar.data.AthkarReminderScheduler
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.domain.model.ReminderMode
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

/**
 * Debug builds only. Turns a reminder on at a fixed time N minutes from now and schedules it
 * through the real scheduler (AlarmManager → AthkarReminderReceiver → notification):
 *   adb -s emulator-5554 shell am broadcast -n com.islamnotify/.athkar.debug.AthkarDebugReceiver --ei minutes 1 --es kind morning
 * It overwrites that reminder's saved time.
 */
@AndroidEntryPoint
class AthkarDebugReceiver : BroadcastReceiver() {

    @Inject lateinit var dataStore: AthkarDataStore
    @Inject lateinit var scheduler: AthkarReminderScheduler

    override fun onReceive(context: Context, intent: Intent) {
        val kind = ReminderKind.entries.firstOrNull { it.name.equals(intent.getStringExtra("kind") ?: "morning", ignoreCase = true) }
            ?: return
        val minutes = intent.getIntExtra("minutes", 1).coerceIn(1, 24 * 60)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val at = LocalTime.now().plusMinutes(minutes.toLong())
                val setting = dataStore.settings.first().reminder(kind)
                    .copy(enabled = true, mode = ReminderMode.FIXED, fixedMinuteOfDay = at.hour * 60 + at.minute)
                dataStore.setReminder(kind, setting)
                scheduler.reschedule(kind)
                Log.d("AthkarReminders", "debug: $kind at ${at.withSecond(0).withNano(0)}")
            } finally {
                pending.finish()
            }
        }
    }
}
