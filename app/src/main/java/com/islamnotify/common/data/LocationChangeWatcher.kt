package com.islamnotify.common.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.events.domain.EventsWork
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.location.data.LocationDataStore
import com.islamnotify.notification.domain.NotificationWork
import com.islamnotify.sounds.domain.SoundsWork
import com.islamnotify.sounds.utils.SoundsUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Restarts the prayer notification, the Azan and the events work when the place they are planned
 * for really changes (see [LocationIdentity.needsRestart]): the first place saved (the intro, or
 * location allowed later), automatic ↔ chosen city, another chosen city, or travel.
 *
 * Without it, these were started only when the main screen opened, on boot and on clock changes:
 * on a fresh install they ran before any location existed and planned nothing, and a new place
 * waited for the next app start or midnight.
 *
 * Each feature keeps its own switch: work the user turned off is never started (nor re-enabled).
 * The identity is saved only after the restart, so a process that dies in between restarts the
 * work on its next start. Like [PrayerInputsWatcher]: start it once per process, and only when the
 * user is unlocked (it reads normal, credential-protected storage).
 */
@Singleton
class LocationChangeWatcher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val locationDataStore: LocationDataStore,
    private val notificationWork: NotificationWork,
    private val soundsWork: SoundsWork,
    private val eventsWork: EventsWork,
    private val crashReporter: CrashReporter
) {
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, t ->
            Log.e(TAG, "watcher failed", t)
            crashReporter.recordNonFatal(t)
        }
    )
    private val prefs by lazy { context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE) }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            locationDataStore.getSavedLocation()
                .map { saved -> saved?.let(LocationIdentity::of) }
                .distinctUntilChanged()
                .collect { current ->
                    val previous = LocationIdentity.decode(prefs.getString(KEY_IDENTITY, null))
                    if (current == null || !LocationIdentity.needsRestart(previous, current)) {
                        return@collect
                    }
                    // No coordinates or names in logs or breadcrumbs.
                    val reason = when {
                        previous == null -> "first place"
                        previous.mode != current.mode -> "mode changed"
                        else -> "place changed"
                    }
                    Log.d(TAG, "location changed ($reason): restarting the prayer work")
                    crashReporter.log("LocationChangeWatcher: $reason, restarting the prayer work")
                    if (restartPrayerWork()) {
                        prefs.edit(commit = true) { putString(KEY_IDENTITY, current.encode()) }
                    }
                }
        }
    }

    /**
     * Each work on its own: one failing doesn't stop the others. Returns false if any failed, so the
     * identity isn't saved and the next start tries again.
     */
    private suspend fun restartPrayerWork(): Boolean {
        val notification = attempt("notification") {
            // Not expedited: this can run while BootReceiver is handling BOOT_COMPLETED (see
            // NotificationWork.startWorkInBackground).
            if (notificationWork.isEnabled().first()) notificationWork.startWorkInBackground(expedited = false)
        }
        val sounds = attempt("sounds") {
            if (SoundsUtils.shouldStartSoundWork(soundsWork.getSoundsConfig().first())) {
                // Same as on boot: clear the alarms planned for the old place, then plan again.
                soundsWork.cancel()
                soundsWork.startScheduling()
            }
        }
        val events = attempt("events") {
            val flags = eventsWork.getEventFlags().first()
            if (flags.isAllEnabled && EventsUtils.areAnySubEventsEnabled(flags)) eventsWork.startWork()
        }
        return notification && sounds && events
    }

    private suspend fun attempt(work: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "restarting $work failed", e)
        crashReporter.recordNonFatal(e, "work" to work)
        false
    }

    private companion object {
        const val TAG = "PrayerSchedule"
        const val PREFS_FILE = "location_change_state"
        const val KEY_IDENTITY = "restarted_for"
    }
}
