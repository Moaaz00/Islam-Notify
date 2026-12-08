package com.islamnotify.common.data

import android.content.Context
import androidx.core.os.UserManagerCompat
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dagger.hilt.android.qualifiers.ApplicationContext
import com.islamnotify.common.domain.CrashReporter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Crashlytics-backed [CrashReporter]. [FirebaseCrashlytics.getInstance] is itself a
 * singleton, so this impl holds no state and is safe as an app-wide [Singleton].
 */
@Singleton
class CrashlyticsReporter @Inject constructor(
    @param:ApplicationContext private val context: Context
) : CrashReporter {

    /**
     * Null before the first unlock after a restart (an alarm can ring then): Crashlytics keeps
     * its state in credential-protected storage, which can't be used yet. Reporting is skipped
     * then. Also null if Firebase isn't initialized for any other reason.
     */
    private val crashlytics: FirebaseCrashlytics?
        get() {
            if (!UserManagerCompat.isUserUnlocked(context)) return null
            return try {
                FirebaseCrashlytics.getInstance()
            } catch (_: IllegalStateException) {
                null
            }
        }

    override fun recordNonFatal(t: Throwable, vararg keys: Pair<String, Any?>) {
        val crashlytics = crashlytics ?: return
        keys.forEach { (key, value) -> setKey(key, value) }
        crashlytics.recordException(t)
    }

    override fun log(message: String) {
        crashlytics?.log(message)
    }

    override fun setKey(key: String, value: Any?) {
        val crashlytics = crashlytics ?: return
        when (value) {
            is Boolean -> crashlytics.setCustomKey(key, value)
            is Int -> crashlytics.setCustomKey(key, value)
            is Long -> crashlytics.setCustomKey(key, value)
            is Float -> crashlytics.setCustomKey(key, value)
            is Double -> crashlytics.setCustomKey(key, value)
            is String -> crashlytics.setCustomKey(key, value)
            null -> crashlytics.setCustomKey(key, "null")
            else -> crashlytics.setCustomKey(key, value.toString())
        }
    }
}
