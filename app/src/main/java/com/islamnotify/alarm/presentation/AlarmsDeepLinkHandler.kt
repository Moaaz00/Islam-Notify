package com.islamnotify.alarm.presentation

import android.content.Intent
import com.islamnotify.alarm.data.AlarmNotifications
import com.islamnotify.common.Screen
import com.islamnotify.common.navigation.DeepLinkHandler
import javax.inject.Inject

/** "Snoozed" / "Missed alarm" notifications and the system's "next alarm" open the Alarms tab. */
class AlarmsDeepLinkHandler @Inject constructor() : DeepLinkHandler {
    override fun routeFor(intent: Intent): Any? =
        if (intent.action == AlarmNotifications.ACTION_OPEN_ALARMS) Screen.Alarms else null
}
