package com.islamnotify.warnings.presentation

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

/** The Android pages (and the one direct action) that fix each problem. */
object StatusFixes {

    /**
     * Whether "Allow" may show Android's permission dialog: Android 13+, not granted, and Android
     * would still show it (it shows the dialog only while the rationale flag is set). Otherwise
     * the app's notification settings are opened instead.
     */
    fun canAskForNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val activity = context.findActivity() ?: return false
        return !granted && activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Whether alarms may show full screen over the lock screen (only Android 14+ can refuse). */
    fun fullScreenAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    /** On Android 13+ turning notifications on here also grants the permission. */
    fun openNotificationSettings(context: Context) = open(
        context,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            appDetails(context)
        }
    )

    /** Android 12/12L "Alarms & reminders" page. */
    fun openExactAlarmSettings(context: Context) = open(
        context,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri(context))
        } else {
            appDetails(context)
        }
    )

    /** Android 14+ "Full-screen notifications" page. */
    fun openFullScreenSettings(context: Context) = open(
        context,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri(context))
        } else {
            appDetails(context)
        }
    )

    /** The app's page in Android settings (battery options live there). */
    fun openAppSettings(context: Context) = open(context, appDetails(context))

    /** User-initiated (button tap): sets the alarm volume to half and shows the system slider. */
    fun raiseAlarmVolume(context: Context) {
        val audio = context.getSystemService(AudioManager::class.java)
        val half = (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) + 1) / 2
        try {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, half, AudioManager.FLAG_SHOW_UI)
        } catch (_: SecurityException) {
            // A Do Not Disturb policy can forbid it; the card simply stays.
        }
    }

    private fun open(context: Context, intent: Intent) {
        val launch = if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent
        try {
            context.startActivity(launch)
        } catch (_: ActivityNotFoundException) {
            // Some builds lack the specific page: the app's page is always there.
            context.startActivity(appDetails(context).apply { flags = launch.flags })
        }
    }

    private fun packageUri(context: Context) = "package:${context.packageName}".toUri()

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context))

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
