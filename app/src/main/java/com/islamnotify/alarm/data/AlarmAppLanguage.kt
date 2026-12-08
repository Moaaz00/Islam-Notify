package com.islamnotify.alarm.data

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat

/**
 * The in-app language for alarm screens and notifications below Android 13.
 *
 * There, AppCompat keeps the user's choice in credential-protected storage and only loads it when
 * one of its activities starts. A process started by an alarm (often before the first unlock after
 * a restart) has neither, and would show the phone's language instead. So a copy of the choice is
 * kept in device-protected storage, refreshed from AppCompat whenever the Alarms tab is open.
 * Android 13+ applies the in-app language to every activity itself.
 */
object AlarmAppLanguage {

    private const val PREFS_FILE = "alarm_app_language"
    private const val KEY_TAGS = "tags"

    private fun prefs(context: Context) = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /** Call only where AppCompat's in-app language is loaded (inside the app's own UI). */
    fun remember(context: Context) {
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags() // "" = phone language
        prefs(context).edit { putString(KEY_TAGS, tags) }
    }

    private fun locales(context: Context): LocaleListCompat {
        val live = AppCompatDelegate.getApplicationLocales()
        if (!live.isEmpty) return live
        return LocaleListCompat.forLanguageTags(prefs(context).getString(KEY_TAGS, "") ?: "")
    }

    /** [base] in the in-app language (with its layout direction) below Android 13. */
    fun localize(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val locale = locales(base)[0] ?: return base
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        return base.createConfigurationContext(config)
    }
}
