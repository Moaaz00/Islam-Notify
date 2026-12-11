package com.islamnotify.athkar.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.islamnotify.R
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.main.presentation.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The morning/evening reminder notifications and their channel. */
@Singleton
class AthkarNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    /**
     * Creates (or renames, after a language change) the channel. Kept inside the feature so the
     * shared channel initializer doesn't need an athkar block; safe to call any number of times.
     */
    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val localized = context.getLocalizedContext()
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.athkar_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = localized.getString(R.string.athkar_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun canPost(): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** Posts the reminder; tapping it opens [listId] on top of whatever screen is open. */
    fun show(kind: ReminderKind, listId: Long, listNameAr: String, listNameEn: String, itemCount: Int) {
        if (!canPost()) return
        ensureChannel()
        val localized = context.getLocalizedContext()
        val arabic = localized.resources.configuration.locales[0].language == "ar"
        val open = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_ATHKAR)
            .putExtra(EXTRA_LIST_ID, listId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentIntent = PendingIntent.getActivity(
            context,
            contentRequestCode(kind),
            open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = localized.getString(
            R.string.athkar_status_with_reminder,
            localized.getString(
                when (kind) {
                    ReminderKind.MORNING -> R.string.athkar_notification_morning
                    ReminderKind.EVENING -> R.string.athkar_notification_evening
                }
            ),
            localized.resources.getQuantityString(R.plurals.athkar_items, itemCount, itemCount)
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.notification_icon)
            .setColor(ContextCompat.getColor(context, R.color.light_green))
            .setContentTitle(if (arabic) listNameAr else listNameEn)
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId(kind), notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post: nothing to show.
        }
    }

    /** Removes the reminder, e.g. once its list is finished. */
    fun cancel(kind: ReminderKind) = NotificationManagerCompat.from(context).cancel(notificationId(kind))

    companion object {
        const val CHANNEL_ID = "athkar_reminders"
        const val ACTION_OPEN_ATHKAR = "com.islamnotify.action.OPEN_ATHKAR"
        const val EXTRA_LIST_ID = "com.islamnotify.extra.ATHKAR_LIST_ID"

        // Athkar's share of the app-wide 6000–6999 range.
        fun notificationId(kind: ReminderKind) = 6001 + kind.ordinal
        fun contentRequestCode(kind: ReminderKind) = 6100 + kind.ordinal
        fun alarmRequestCode(kind: ReminderKind) = 6110 + kind.ordinal
    }
}
