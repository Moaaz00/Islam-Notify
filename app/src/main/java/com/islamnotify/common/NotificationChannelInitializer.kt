package com.islamnotify.common

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.islamnotify.R
import com.islamnotify.alarm.data.AlarmNotifications
import com.islamnotify.common.AppUtils.getLocalizedContext
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registers the app's notification channels. Called from [com.islamnotify.android.Application.onCreate]
 * so channels exist in every process — including background receiver/worker processes that never open
 * the UI. Without this, an expedited worker's foreground notification would post to a not-yet-created
 * channel and crash with "Bad notification for startForeground".
 */
@Singleton
class NotificationChannelInitializer @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val localizedContext = context.getLocalizedContext()
            val prayersName = localizedContext.getString(R.string.prayer_notification_channel_name)
            val prayersDescription =
                localizedContext.getString(R.string.prayer_notification_channel_description)
            val importance = NotificationManager.IMPORTANCE_HIGH

            val eventsName = localizedContext.getString(R.string.events_notification_channel_name)
            val eventsDescription =
                localizedContext.getString(R.string.events_notification_channel_description)

            // The always-on prayer times notification: high importance so it sorts above other
            // apps' notifications, but no sound and no badge on the app icon (launchers add a dot
            // for any notification with a title or text). It doesn't pop up because the
            // notification itself never alerts (see PrayerNotificationRenderer).
            // New id: the old channel showed badges, and that can't be changed after creation.
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            val oldPrayersChannel =
                notificationManager.getNotificationChannel(AppUtils.OLD_PRAYER_NOTIFICATION_CHANNEL_ID)
            val prayersChannel = NotificationChannel(
                AppUtils.PRAYER_NOTIFICATION_CHANNEL_ID,
                prayersName,
                // Keep the user's choice if they had turned the old channel off or down.
                minOf(
                    oldPrayersChannel?.importance ?: NotificationManager.IMPORTANCE_HIGH,
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
            prayersChannel.setSound(null, null)
            prayersChannel.description = prayersDescription
            prayersChannel.enableVibration(false)
            prayersChannel.vibrationPattern = null
            prayersChannel.setShowBadge(false)
            prayersChannel.lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            // Deleting it also removes the notification posted on it; the prayer-schedule hook
            // that runs on every app start (also after an app update) posts it again on the new one.
            if (oldPrayersChannel != null) {
                notificationManager.deleteNotificationChannel(AppUtils.OLD_PRAYER_NOTIFICATION_CHANNEL_ID)
            }

            val eventsChannel =
                NotificationChannel(AppUtils.EVENTS_NOTIFICATION_CHANNEL_ID, eventsName, importance)
            eventsChannel.description = eventsDescription
            eventsChannel.lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC

            val mediaName = localizedContext.getString(R.string.sounds_notification_channel_name)
            val mediaDescription =
                localizedContext.getString(R.string.sounds_notification_channel_description)
            val mediaChannel = NotificationChannel(
                AppUtils.SOUNDS_NOTIFICATION_CHANNEL_ID,
                mediaName,
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = mediaDescription
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
                vibrationPattern = null
            }

            val othersChannel = NotificationChannel(
                AppUtils.OTHERS_NOTIFICATION_CHANNEL_ID,
                localizedContext.getString(R.string.others_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                enableVibration(false)
                vibrationPattern = null
            }


            // Register the channels with the system
            notificationManager.apply {
                createNotificationChannels(
                    listOf(
                        prayersChannel,
                        eventsChannel,
                        mediaChannel,
                        othersChannel
                    )
                )
            }

            // ===== Prayer Alarms channels =====
            // Ringing alarm: high importance with a bundled 100 ms silent WAV so OEMs (Samsung One
            // UI) classify the channel as noisy and display the heads-up popup when the screen is
            // on, while AlarmRingingService plays the actual alarm audio and vibration itself.
            val oldRingChannel =
                notificationManager.getNotificationChannel(AlarmNotifications.OLD_RING_CHANNEL_ID)
            val alarmChannel = NotificationChannel(
                AlarmNotifications.RING_CHANNEL_ID,
                localizedContext.getString(R.string.alarm_notification_channel_name),
                minOf(
                    oldRingChannel?.importance ?: NotificationManager.IMPORTANCE_HIGH,
                    NotificationManager.IMPORTANCE_HIGH
                )
            ).apply {
                setSound(
                    AlarmNotifications.ringChannelSoundUri(context),
                    AlarmNotifications.ringChannelAudioAttributes()
                )
                enableVibration(false)
                vibrationPattern = null
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            // "Snoozed until…" / "Missed alarm": visible but silent, no heads-up.
            val alarmStatusChannel = NotificationChannel(
                AlarmNotifications.STATUS_CHANNEL_ID,
                localizedContext.getString(R.string.alarm_status_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = localizedContext.getString(R.string.alarm_status_channel_description)
                setSound(null, null)
                enableVibration(false)
                vibrationPattern = null
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            notificationManager.apply {
                deleteNotificationChannel(AppUtils.ALARM_NOTIFICATION_CHANNEL) // no-op if absent
                if (oldRingChannel != null) {
                    deleteNotificationChannel(AlarmNotifications.OLD_RING_CHANNEL_ID)
                }
                createNotificationChannels(listOf(alarmChannel, alarmStatusChannel))
            }

        }
    }
}
