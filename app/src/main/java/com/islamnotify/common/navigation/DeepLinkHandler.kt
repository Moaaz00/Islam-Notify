package com.islamnotify.common.navigation

import android.content.Intent

/**
 * Turns an Intent that opened MainActivity (a notification tap, the system's "next alarm", …)
 * into a navigation route. Each feature contributes one with `@Binds @IntoSet` in its own Hilt
 * module; MainActivity asks them in turn and navigates to the first non-null route, so adding a
 * deep link needs no MainActivity edit.
 *
 * Use a unique intent action per feature (e.g. "com.islamnotify.action.OPEN_ALARMS").
 */
interface DeepLinkHandler {
    /** The route to open for [intent], or null if the intent isn't this feature's. */
    fun routeFor(intent: Intent): Any?
}
