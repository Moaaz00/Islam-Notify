package com.islamnotify.warnings.data

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.islamnotify.alarm.data.AlarmNotifications
import com.islamnotify.warnings.domain.DeviceStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Reads what Android reports right now; each API only on the Android versions that have it. */
class AndroidDeviceStatusReader @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    fun read(): DeviceStatus {
        val notifications = NotificationManagerCompat.from(context)
        val ringingChannel = notifications.getNotificationChannelCompat(AlarmNotifications.RING_CHANNEL_ID)
        return DeviceStatus(
            notificationPermissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
            appNotificationsEnabled = notifications.areNotificationsEnabled(),
            alarmChannelBlocked = ringingChannel != null &&
                ringingChannel.importance == NotificationManagerCompat.IMPORTANCE_NONE,
            canScheduleExactAlarms = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
            canUseFullScreenIntent = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent(),
            alarmVolume = context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM),
            backgroundRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                context.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
            standbyBucketRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                context.getSystemService(UsageStatsManager::class.java).appStandbyBucket ==
                UsageStatsManager.STANDBY_BUCKET_RESTRICTED
        )
    }
}
