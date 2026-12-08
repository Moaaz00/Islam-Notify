package com.islamnotify.alarm.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.os.UserManagerCompat
import com.islamnotify.common.domain.CrashReporter
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * After a restart, before the first unlock (e.g. a system update at 3 a.m.): Android has dropped
 * every alarm and the normal "boot completed" only comes after unlock. This re-registers the rings
 * kept in device-protected storage ([LockedBootStore]) so the Fajr alarm still rings.
 *
 * Touches nothing in credential-protected storage (no Room, DataStore, WorkManager or Firebase).
 * Once the user unlocks, BootReceiver's normal reschedule takes over.
 */
@AndroidEntryPoint
class LockedBootReceiver : BroadcastReceiver() {

    @Inject lateinit var store: LockedBootStore
    @Inject lateinit var scheduler: AndroidAlarmScheduler
    @Inject lateinit var crashReporter: CrashReporter

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        // Without file-based encryption (or already unlocked) BOOT_COMPLETED follows right away.
        if (UserManagerCompat.isUserUnlocked(context)) return
        try {
            val now = System.currentTimeMillis()
            val rings = store.snapshot().rings
            // Rings that came due while the phone was off are left for after unlock: the normal
            // reschedule reports them as missed and sets their next ring.
            rings.filter { it.at > now }.forEach(scheduler::registerLocked)
            Log.d(TAG, "locked boot: re-registered ${rings.count { it.at > now }} of ${rings.size} ring(s)")
        } catch (e: Exception) {
            Log.e(TAG, "locked boot re-registration failed", e)
            crashReporter.recordNonFatal(e)
        }
    }

    private companion object {
        const val TAG = "AlarmFlow"
    }
}
