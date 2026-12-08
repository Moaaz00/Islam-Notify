package com.islamnotify.athkar.presentation

import android.content.Intent
import com.islamnotify.athkar.data.AthkarNotifications
import com.islamnotify.common.Screen
import com.islamnotify.common.navigation.DeepLinkHandler
import javax.inject.Inject

/** A reminder tap opens its list (or the athkar tab if the intent carries no list). */
class AthkarDeepLinkHandler @Inject constructor() : DeepLinkHandler {
    override fun routeFor(intent: Intent): Any? {
        if (intent.action != AthkarNotifications.ACTION_OPEN_ATHKAR) return null
        val listId = intent.getLongExtra(AthkarNotifications.EXTRA_LIST_ID, -1L)
        return if (listId > 0) Screen.AthkarList(listId) else Screen.Athkar
    }
}
