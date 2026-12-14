package com.islamnotify.common.data

import android.util.Log
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.PrayerScheduleListener
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Calls every [PrayerScheduleListener] contributed by the features. Each call is isolated: an
 * exception in one listener is reported and the remaining listeners still run.
 */
@Singleton
class PrayerScheduleNotifier @Inject constructor(
    private val listeners: Set<@JvmSuppressWildcards PrayerScheduleListener>,
    private val crashReporter: CrashReporter
) {

    suspend fun notifyChanged(reason: PrayerScheduleListener.Reason): Boolean {
        var complete = true
        Log.d(TAG, "notifyChanged: $reason -> ${listeners.size} listener(s)")
        for (listener in listeners) {
            try {
                listener.onPrayerScheduleChanged(reason)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                complete = false
                Log.e(TAG, "listener ${listener::class.java.simpleName} failed for $reason", e)
                crashReporter.recordNonFatal(e, "listener" to listener::class.java.name, "reason" to reason.name)
            }
        }
        return complete
    }

    private companion object {
        const val TAG = "PrayerSchedule"
    }
}
