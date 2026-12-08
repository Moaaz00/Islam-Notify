package com.islamnotify.alarm.presentation

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

/** Things that would stop alarms from working, each fixed by one button on the Alarms tab. */
enum class AlarmWarning {
    NOTIFICATIONS_OFF,
    EXACT_ALARMS_OFF,
    FULL_SCREEN_OFF,
    ALARM_VOLUME_OFF,
    NO_LOCATION
}

object AlarmWarnings {

    /** Device-level problems (location is added by the ViewModel). */
    fun check(context: Context): List<AlarmWarning> = buildList {
        if (!notificationsAllowed(context)) add(AlarmWarning.NOTIFICATIONS_OFF)
        if (!exactAlarmsAllowed(context)) add(AlarmWarning.EXACT_ALARMS_OFF)
        if (!fullScreenAllowed(context)) add(AlarmWarning.FULL_SCREEN_OFF)
        if (alarmVolume(context) == 0) add(AlarmWarning.ALARM_VOLUME_OFF)
    }

    fun notificationsAllowed(context: Context): Boolean {
        val permission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!permission) return false
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        // The ringing channel switched off counts too: alarms refuse to ring without it.
        val ringing = manager.getNotificationChannelCompat(com.islamnotify.alarm.data.AlarmNotifications.RING_CHANNEL_ID)
        return ringing == null || ringing.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    /** Only Android 12/12L can turn this off; 13+ has USE_EXACT_ALARM. */
    fun exactAlarmsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Android 14+ may not grant full-screen intents by default. */
    fun fullScreenAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun alarmVolume(context: Context): Int =
        (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getStreamVolume(AudioManager.STREAM_ALARM)

    /** Opens the settings screen that fixes [warning] (location is handled by the caller). */
    fun fix(context: Context, warning: AlarmWarning) {
        val pkg = "package:${context.packageName}".toUri()
        val intent = when (warning) {
            AlarmWarning.NOTIFICATIONS_OFF -> appNotificationSettings(context)
            AlarmWarning.EXACT_ALARMS_OFF ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
                } else null
            AlarmWarning.FULL_SCREEN_OFF ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
                } else null
            AlarmWarning.ALARM_VOLUME_OFF -> {
                raiseAlarmVolume(context)
                null
            }
            AlarmWarning.NO_LOCATION -> null
        } ?: return
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Some builds don't have the specific page: fall back to the app's settings.
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        }
    }

    private fun appNotificationSettings(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
        }

    /** User-initiated (button tap): sets the alarm volume to half and shows the system slider. */
    private fun raiseAlarmVolume(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val half = (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) + 1) / 2
        try {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, half, AudioManager.FLAG_SHOW_UI)
        } catch (_: SecurityException) {
            // Do Not Disturb policy can forbid it; the warning simply stays.
        }
    }
}
