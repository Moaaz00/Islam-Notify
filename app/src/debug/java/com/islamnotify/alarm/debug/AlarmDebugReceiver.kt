package com.islamnotify.alarm.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalTime
import javax.inject.Inject

/**
 * Debug builds only. Creates a test alarm from adb and schedules it:
 *
 *   adb shell am broadcast -n com.islamnotify/.alarm.debug.AlarmDebugReceiver --ei minutes 1
 *       a one-time fixed alarm 1 minute from now (rounded up to the next whole minute)
 *   ... --es prayer FAJR --ei offset -10
 *       a one-time prayer alarm instead (any PrayerTypes name)
 *   ... --ei maxSnoozes 0
 *       snoozing not allowed (default 3)
 *   adb shell am broadcast -n com.islamnotify/.alarm.debug.AlarmDebugReceiver --ez clear true
 *       deletes every alarm
 *   adb shell am broadcast -n com.islamnotify/.alarm.debug.AlarmDebugReceiver --el disable 3
 *       switches alarm 3 off (as the list's switch does)
 */
@AndroidEntryPoint
class AlarmDebugReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: AlarmRepository
    @Inject lateinit var scheduler: AlarmScheduler

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (intent.getBooleanExtra("clear", false)) {
                    repository.getAll().forEach {
                        scheduler.cancel(it.id)
                        repository.delete(it.id)
                    }
                    Log.d(TAG, "cleared all alarms")
                    return@launch
                }
                val disableId = intent.getLongExtra("disable", -1L)
                if (disableId > 0) {
                    repository.get(disableId)?.let { repository.save(it.copy(enabled = false)) }
                    scheduler.reschedule(disableId)
                    Log.d(TAG, "debug alarm $disableId switched off: ${repository.get(disableId)}")
                    return@launch
                }
                val maxSnoozes = intent.getIntExtra("maxSnoozes", 3)
                val prayer = intent.getStringExtra("prayer")
                val alarm = if (prayer != null) {
                    PrayerAlarm(
                        kind = AlarmKind.PRAYER,
                        prayer = PrayerTypes.valueOf(prayer),
                        offsetMinutes = intent.getIntExtra("offset", 0),
                        name = "Debug $prayer",
                        nameIsCustom = true,
                        maxSnoozes = maxSnoozes
                    )
                } else {
                    val at = LocalTime.now().plusMinutes(intent.getIntExtra("minutes", 1).toLong())
                    PrayerAlarm(
                        kind = AlarmKind.FIXED,
                        hour = at.hour,
                        minute = at.minute,
                        name = "Debug alarm",
                        nameIsCustom = true,
                        maxSnoozes = maxSnoozes
                    )
                }
                val id = repository.save(alarm)
                scheduler.reschedule(id)
                Log.d(TAG, "debug alarm $id scheduled: ${repository.get(id)}")
            } catch (e: Exception) {
                Log.e(TAG, "debug alarm failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "AlarmFlow"
    }
}
