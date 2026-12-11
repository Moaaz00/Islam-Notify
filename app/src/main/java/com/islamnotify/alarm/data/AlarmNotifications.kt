package com.islamnotify.alarm.data

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.islamnotify.R
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.presentation.AlarmRingingActivity
import com.islamnotify.alarm.presentation.AlarmText
import com.islamnotify.main.presentation.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds and posts the alarm notifications. IDs and PendingIntent request codes stay inside the
 * range reserved for alarms (7000–7999).
 */
@Singleton
class AlarmNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    companion object {
        /** Foreground notification of the ring in progress. */
        const val RING_NOTIFICATION_ID = 7000

        /**
         * Channel of the ringing alarm (high importance, for the full-screen intent and heads-up).
         * V2 uses a bundled 100 ms silent WAV as channel sound instead of setSound(null, null):
         * Samsung One UI treats IMPORTANCE_HIGH channels with null sound + no vibration as
         * non-noisy and suppresses the heads-up popup when the screen is on. Old IDs are deleted
         * on channel setup.
         */
        const val OLD_RING_CHANNEL_ID = "ALARM_RINGING_CHANNEL"
        const val RING_CHANNEL_ID = "ALARM_RINGING_CHANNEL_V2"

        /** Bundled pure-silence WAV used so OEMs (Samsung One UI) allow heads-up popups. */
        fun ringChannelSoundUri(context: Context): Uri =
            "android.resource://${context.packageName}/${R.raw.alarm_channel_silence}".toUri()

        fun ringChannelAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        /** Channel for "Snoozed until…" and "Missed alarm" (default importance, silent). */
        const val STATUS_CHANNEL_ID = "ALARM_STATUS_NOTIFICATION_CHANNEL"

        /** Request code for the app-wide alarm PendingIntents (ring screen, open Alarms, service actions). */
        const val REQUEST_CODE_SHARED = 7000

        /** Intent action that opens the app on the Alarms tab. */
        const val ACTION_OPEN_ALARMS = "com.islamnotify.action.OPEN_ALARMS"

        /** Per-alarm id / request code inside 7001–7999. */
        fun slotOf(alarmId: Long): Int = 7001 + (alarmId % 999).toInt()
    }

    /** Notification texts in the in-app language (also before unlock and from background processes). */
    private fun localized(): Context = AlarmAppLanguage.localize(context)

    // ---------------------------------------------------------------- PendingIntents

    fun ringingScreenIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_CODE_SHARED,
        Intent(context, AlarmRingingActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
        ),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun openAlarmsIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_CODE_SHARED,
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_ALARMS)
            // SINGLE_TOP: an open app gets onNewIntent instead of being recreated.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun serviceAction(action: String): PendingIntent = PendingIntent.getService(
        context,
        REQUEST_CODE_SHARED,
        Intent(context, AlarmRingingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun dismissSnoozeIntent(alarmId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        slotOf(alarmId),
        Intent(context, AlarmRingReceiver::class.java)
            .setAction(AlarmRingReceiver.ACTION_DISMISS_SNOOZE)
            .setData("islamnotify-alarm://snooze/$alarmId".toUri())
            .putExtra(AlarmRingReceiver.EXTRA_ALARM_ID, alarmId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    // ---------------------------------------------------------------- ringing

    /**
     * Minimal placeholder passed to startForeground the instant the service starts, before the
     * alarm row is loaded. Must keep fullScreen = true on this initial post of RING_NOTIFICATION_ID
     * because Android only launches a full-screen intent on a newly posted notification, not when
     * an already-active foreground notification is updated milliseconds later. AlarmRingingActivity
     * waits briefly for session.state, and AlarmRingingService immediately replaces this via a
     * serialized startForeground() call with the real name, time, Snooze, and Stop actions.
     */
    fun provisionalRinging(): Notification {
        val ctx = localized()
        return ringingBuilder(
            title = ctx.getString(R.string.alarm_default_title),
            text = null,
            subText = null,
            fullScreen = true,
            onlyAlertOnce = false
        )
            .addAction(0, ctx.getString(R.string.alarm_stop), serviceAction(AlarmRingingService.ACTION_STOP))
            .build()
            .apply { flags = flags or Notification.FLAG_INSISTENT }
    }

    fun ringing(state: AlarmRingingSession.State, onlyAlertOnce: Boolean = true): Notification {
        val ctx = localized()
        val now = ZonedDateTime.now()
        val timeText = AlarmText.time(
            ctx,
            ZonedDateTime.ofInstant(Instant.ofEpochMilli(state.startedAt), ZoneId.systemDefault())
        )
        // Fixed-time alarms highlight the clock time as the primary line and show "Fixed time"
        // (with any custom name) in the secondary top header; prayer alarms keep their existing layout.
        val fixedOnly = state.alarms.isNotEmpty() && state.alarms.all { it.kind == AlarmKind.FIXED }
        val title: String
        val text: String?
        val subText: String?
        if (fixedOnly) {
            val customName = state.alarms.mapNotNull { it.name.takeIf(String::isNotBlank) }
                .distinct()
                .joinToString(" · ")
                .takeIf { it.isNotBlank() }
            val fixedLabel = ctx.getString(R.string.alarm_fixed_time)
            subText = if (customName != null) "$customName · $fixedLabel" else fixedLabel
            title = timeText
            text = when {
                state.inCall -> ctx.getString(R.string.alarm_in_call_text)
                state.info != null -> AlarmText.infoLine(ctx, state.info, now)
                else -> null
            }
        } else {
            subText = null
            title = ctx.getString(
                R.string.alarm_ringing_title,
                AlarmText.ringTitle(ctx, state.alarms),
                timeText
            )
            text = when {
                state.inCall -> ctx.getString(R.string.alarm_in_call_text)
                state.info != null -> AlarmText.infoLine(ctx, state.info, now)
                else -> state.alarms.firstOrNull()?.let { AlarmText.rule(ctx, it) }
            }
        }
        val builder = ringingBuilder(title, text, subText, fullScreen = true, onlyAlertOnce = onlyAlertOnce)
        if (state.canSnooze) {
            builder.addAction(
                0,
                ctx.getString(R.string.alarm_snooze_action, AlarmText.duration(ctx, state.selectedSnoozeMinutes.toLong())),
                serviceAction(AlarmRingingService.ACTION_SNOOZE)
            )
        }
        builder.addAction(0, ctx.getString(R.string.alarm_stop), serviceAction(AlarmRingingService.ACTION_STOP))
        return builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
    }

    private fun ringingBuilder(
        title: String,
        text: String?,
        subText: String?,
        fullScreen: Boolean,
        onlyAlertOnce: Boolean
    ): NotificationCompat.Builder {
        val screen = ringingScreenIntent()
        val builder = NotificationCompat.Builder(context, RING_CHANNEL_ID)
            .setSmallIcon(R.drawable.notification_icon)
            .setColor(ContextCompat.getColor(context, R.color.light_green))
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(subText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(onlyAlertOnce)
            // Request a separate group for the ringing alarm. Android controls its final
            // placement in the shade, including automatic regrouping on newer versions.
            .setGroup(GROUP_RINGING)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
            // Android 14+ lets users swipe ongoing notifications away: re-post while still ringing
            // so Snooze/Stop stay reachable in the shade until acted on.
            .setDeleteIntent(serviceAction(AlarmRingingService.ACTION_REPOST_NOTIFICATION))
            .setContentIntent(screen)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            // Pre-Oreo has no channels: a silent sound URI ensures OEMs still show heads-up.
            builder.setSound(ringChannelSoundUri(context))
        }
        if (fullScreen) builder.setFullScreenIntent(screen, true)
        return builder
    }

    /**
     * Creates the two alarm channels if they don't exist yet (no-op otherwise; user changes are
     * kept). Needed before startForeground on the before-unlock path, where Application skips
     * channel setup and the ringing channel may be new in this version.
     */
    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        if (manager.getNotificationChannel(RING_CHANNEL_ID) == null) {
            val oldRing = manager.getNotificationChannel(OLD_RING_CHANNEL_ID)
            manager.createNotificationChannel(
                android.app.NotificationChannel(
                    RING_CHANNEL_ID,
                    context.getString(R.string.alarm_notification_channel_name),
                    minOf(
                        oldRing?.importance ?: android.app.NotificationManager.IMPORTANCE_HIGH,
                        android.app.NotificationManager.IMPORTANCE_HIGH
                    )
                ).apply {
                    setSound(ringChannelSoundUri(context), ringChannelAudioAttributes())
                    enableVibration(false)
                    lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                }
            )
            if (oldRing != null) manager.deleteNotificationChannel(OLD_RING_CHANNEL_ID)
        }
        if (manager.getNotificationChannel(STATUS_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                android.app.NotificationChannel(
                    STATUS_CHANNEL_ID,
                    context.getString(R.string.alarm_status_channel_name),
                    android.app.NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                }
            )
        }
    }

    /**
     * Whether the ringing notification can be shown at all (permission granted, app notifications
     * on, ringing channel not blocked). Without it there'd be no screen and no buttons.
     */
    fun canPostRinging(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannelCompat(RING_CHANNEL_ID)
        return channel == null || channel.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    // ---------------------------------------------------------------- status

    fun postSnoozed(alarm: PrayerAlarm, automatic: Boolean) {
        val until = alarm.snoozedUntil ?: return
        val ctx = localized()
        val time = AlarmText.time(ctx, ZonedDateTime.ofInstant(Instant.ofEpochMilli(until), ZoneId.systemDefault()))
        val left = (alarm.maxSnoozes - alarm.snoozeCount).coerceAtLeast(0)
        val notification = statusBuilder(
            title = ctx.getString(if (automatic) R.string.alarm_snoozed_auto_title else R.string.alarm_snoozed_title, time),
            text = listOfNotNull(
                AlarmText.name(ctx, alarm),
                ctx.resources.getQuantityString(R.plurals.alarm_snoozes_left, left, left)
            ).joinToString(" · ")
        )
            .setOngoing(true)
            .addAction(0, ctx.getString(R.string.alarm_dismiss), dismissSnoozeIntent(alarm.id))
            .build()
        notify(slotOf(alarm.id), notification)
    }

    fun postMissed(alarm: PrayerAlarm, ringAt: Long) {
        val ctx = localized()
        val time = AlarmText.time(ctx, ZonedDateTime.ofInstant(Instant.ofEpochMilli(ringAt), ZoneId.systemDefault()))
        val notification = statusBuilder(
            title = ctx.getString(R.string.alarm_missed_title, time),
            text = AlarmText.name(ctx, alarm) ?: AlarmText.rule(ctx, alarm)
        ).setAutoCancel(true).build()
        notify(slotOf(alarm.id), notification)
    }

    fun cancelStatus(alarmId: Long) {
        NotificationManagerCompat.from(context).cancel(slotOf(alarmId))
    }

    private fun statusBuilder(title: String, text: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, STATUS_CHANNEL_ID)
            .setSmallIcon(R.drawable.notification_icon)
            .setColor(ContextCompat.getColor(context, R.color.light_green))
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAlarmsIntent())
            .setGroup(GROUP_ALARMS)

    /** Updates the ringing notification (the service already holds it in the foreground). */
    fun updateRinging(notification: Notification) = notify(RING_NOTIFICATION_ID, notification)

    private fun notify(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call; nothing else to do.
        }
    }

    private val GROUP_ALARMS = "com.islamnotify.group.ALARMS"
    private val GROUP_RINGING = "com.islamnotify.group.ALARM_RINGING"
}
