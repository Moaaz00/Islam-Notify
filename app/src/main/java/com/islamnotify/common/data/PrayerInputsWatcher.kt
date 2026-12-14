package com.islamnotify.common.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.PrayerScheduleListener
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Fires [PrayerScheduleListener.Reason.PRAYER_INPUTS_CHANGED] whenever the saved location,
 * calculation method or minute adjustments change — whoever wrote them (settings screen, a
 * location refresh, the automatic method for a new country). No feature has to call it.
 *
 * The last fingerprint is persisted, so a change made in a process that died before the
 * listeners ran is still caught the next time any process starts. On the very first run (nothing
 * saved yet) it saves the fingerprint and fires once; listeners are idempotent, so that's harmless.
 *
 * Start it once per process from Application.onCreate, and only when the user is unlocked
 * (it reads normal, credential-protected storage).
 */
@Singleton
class PrayerInputsWatcher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val reader: PrayerInputsReader,
    private val notifier: PrayerScheduleNotifier,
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

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            reader.changes()
                .map { it?.fingerprint ?: PrayerInputs.NO_LOCATION }
                // Location and the auto method are often written back to back: one event, not two.
                .debounce(DEBOUNCE_MS)
                .distinctUntilChanged()
                .collect { fingerprint ->
                    val saved = prefs.getString(KEY_FINGERPRINT, null)
                    if (fingerprint == saved) return@collect
                    Log.d(TAG, "prayer inputs changed (first run: ${saved == null})")
                    val reason = PrayerScheduleListener.Reason.PRAYER_INPUTS_CHANGED
                    if (!notifier.notifyChanged(reason)) {
                        delay(2_000)
                        // Leave the last applied fingerprint intact on failure so next launch retries.
                        if (!notifier.notifyChanged(reason)) return@collect
                    }
                    prefs.edit(commit = true) { putString(KEY_FINGERPRINT, fingerprint) }
                }
        }
    }

    private companion object {
        const val TAG = "PrayerSchedule"
        const val PREFS_FILE = "prayer_schedule_state"
        const val KEY_FINGERPRINT = "inputs_fingerprint"
        const val DEBOUNCE_MS = 1_500L
    }
}
