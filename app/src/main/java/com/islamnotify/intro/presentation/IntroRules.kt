package com.islamnotify.intro.presentation

import com.islamnotify.common.domain.PermissionOutcome
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.presentation.access.LocationAccessState
import com.islamnotify.location.presentation.settings.LocationSheetRules
import com.islamnotify.location.presentation.settings.LocationStatus

enum class IntroPage { WELCOME, FEATURES, LOCATION, NOTIFICATIONS, READY }

/** The two ways to set the place on the location page. */
enum class LocationWay { AUTOMATIC, CITY }

/** The notification question as its page shows it. */
enum class NotificationAnswer { NOT_ASKED, ON, OFF }

/** The intro's page and answer logic. Pure, so it is unit-tested on the JVM. */
object IntroRules {

    /** Android 13: the first version where notifications are a runtime permission. */
    private const val NOTIFICATION_PERMISSION_SDK = 33

    /**
     * The pages, fixed when the intro starts (so the notification page stays once allowed): the
     * notification question only where Android asks it, and only while it isn't allowed yet.
     */
    fun pages(sdkInt: Int, notificationsAllowed: Boolean): List<IntroPage> =
        if (sdkInt >= NOTIFICATION_PERMISSION_SDK && !notificationsAllowed) IntroPage.entries
        else IntroPage.entries - IntroPage.NOTIFICATIONS

    /**
     * How many pages can be reached by Next or a swipe: up to the location page until a place is
     * saved, then all of them.
     */
    fun reachablePages(pages: List<IntroPage>, placeSaved: Boolean): Int =
        if (placeSaved) pages.size else pages.indexOf(IntroPage.LOCATION) + 1

    /**
     * Whether "Use my location", tapped at [automaticTappedAt] in this intro, is still the user's
     * last choice: no city was chosen after it. Opening the city search alone changes nothing.
     */
    fun tryingAutomatic(automaticTappedAt: Long?, savedMode: LocationMode?, savedAt: Long?): Boolean =
        automaticTappedAt != null &&
            !(savedMode == LocationMode.CHOSEN_CITY && savedAt != null && savedAt >= automaticTappedAt)

    /**
     * The way the location page marks as chosen: "Use my location" while it is being tried (finding,
     * or a problem in its way), otherwise the way the saved place came from.
     */
    fun selectedWay(tryingAutomatic: Boolean, savedMode: LocationMode?): LocationWay? =
        if (tryingAutomatic) LocationWay.AUTOMATIC
        else when (savedMode) {
            LocationMode.AUTOMATIC -> LocationWay.AUTOMATIC
            LocationMode.CHOSEN_CITY -> LocationWay.CITY
            null -> null
        }

    /**
     * The status line under the choices: what "Use my location" is doing or ran into, only while
     * it is being tried (finding always shows), so "blocked" never shows before an attempt here.
     */
    fun locationStatus(access: LocationAccessState, tryingAutomatic: Boolean): LocationStatus? =
        if (tryingAutomatic || access == LocationAccessState.FINDING) {
            LocationSheetRules.status(mode = null, access = access, problem = null, automaticRequested = true)
        } else {
            null
        }

    /** The page after a request: a refusal and a dismissal both leave notifications off. */
    fun afterRequest(outcome: PermissionOutcome): NotificationAnswer =
        if (outcome == PermissionOutcome.GRANTED) NotificationAnswer.ON else NotificationAnswer.OFF

    /** The page when it is shown again (back from Android's settings, where it can change). */
    fun afterCheck(current: NotificationAnswer, granted: Boolean): NotificationAnswer = when {
        granted -> NotificationAnswer.ON
        current == NotificationAnswer.ON -> NotificationAnswer.OFF
        else -> current
    }
}
