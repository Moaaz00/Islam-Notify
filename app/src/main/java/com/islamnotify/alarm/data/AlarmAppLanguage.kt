package com.islamnotify.alarm.data

import android.app.Activity
import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.os.UserManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The in-app language for the ringing screen and alarm notifications, also where Android can't
 * apply it by itself:
 * - Android 13+ keeps each app's language in storage that can't be read before the first unlock
 *   after a restart, so an alarm ringing then would show the phone's language.
 * - Below 13, AppCompat loads the choice only when one of its activities starts, so a process
 *   started by an alarm doesn't know it (and before unlock its file can't be read at all).
 *
 * So a copy of the choice is kept in device-protected storage, refreshed by [Tracker] whenever
 * one of the app's screens is shown, and applied by [localize] when the system hasn't.
 */
object AlarmAppLanguage {

    private const val TAG = "AlarmFlow"
    private const val PREFS_FILE = "alarm_app_language"
    private const val KEY_TAGS = "tags"

    /** Last value read or written ("" = phone language); null until first known in this process. */
    @Volatile
    private var cachedTags: String? = null
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(context: Context) = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** [base] in the in-app language, with its layout direction (RTL for Arabic), if not already. */
    fun localize(base: Context): Context {
        val locale = LocaleListCompat.forLanguageTags(currentTags(base))[0] ?: return base
        val config = Configuration(base.resources.configuration)
        val applied = config.locales[0]
        // Already applied by the system (keeps its regional extras, e.g. the number style).
        if (applied != null && applied.language == locale.language && applied.script == locale.script) return base
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    /** The in-app choice as language tags ("" = phone language). */
    private fun currentTags(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && UserManagerCompat.isUserUnlocked(context)) {
            platformTags(context)?.let { return it }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            // Non-empty only once AppCompat has loaded the choice in this process: then it's fresh.
            val loaded = AppCompatDelegate.getApplicationLocales()
            if (!loaded.isEmpty) return loaded.toLanguageTags()
        }
        return cachedTags ?: synchronized(lock) {
            (prefs(context).getString(KEY_TAGS, "") ?: "").also { cachedTags = it }
        }
    }

    /** Android 13+: the system's per-app setting (readable once unlocked). */
    private fun platformTags(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags()
        }.getOrNull()
    }

    /** Android 13+, once unlocked: refreshes the copy from the system's setting (cheap: a system call, a write only on change). */
    fun refreshFromSystem(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !UserManagerCompat.isUserUnlocked(context)) return
        platformTags(context)?.let { store(context, it) }
    }

    private fun store(context: Context, tags: String) = synchronized(lock) {
        if (cachedTags == tags) return
        val prefs = prefs(context)
        if (prefs.getString(KEY_TAGS, null) != tags) {
            prefs.edit().putString(KEY_TAGS, tags).commit() // on the background scope
            Log.d(TAG, "app language copy: '$tags'")
        }
        cachedTags = tags
    }

    /**
     * Keeps the copy fresh: register once in Application.onCreate. Runs only an in-memory compare
     * on the main thread; the lookup and any write happen in the background, only when unlocked,
     * and only from screens where the choice is really known.
     */
    val Tracker: Application.ActivityLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            val app = activity.applicationContext
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                scope.launch { refreshFromSystem(app) }
            } else {
                // Below 13 only AppCompat activities have the choice loaded (the ringing screen
                // isn't one, and before unlock AppCompat can't read it).
                if (activity !is AppCompatActivity) return
                val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
                if (tags == cachedTags) return
                scope.launch {
                    if (UserManagerCompat.isUserUnlocked(app)) store(app, tags)
                }
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}
