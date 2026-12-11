package com.islamnotify.intro.presentation

import com.islamnotify.common.domain.PermissionOutcome
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.presentation.access.LocationAccessState
import com.islamnotify.location.presentation.settings.LocationSheetRules
import com.islamnotify.location.presentation.settings.LocationStatus

enum class IntroPage { WELCOME, FEATURES, LOCATION, NOTIFICATIONS, READY }

/** The two ways to set the place on the location page. */
enum class LocationWay { AUTOMATIC, CITY }

/** The welcome page's space above the icon, the icon's size and the gap under it, in dp. */
data class WelcomeSpacing(val topDp: Float, val iconDp: Float, val gapDp: Float) {
    companion object {
        val NORMAL = WelcomeSpacing(topDp = 64f, iconDp = 120f, gapDp = 40f)
    }
}

/** The bottom bar's button. */
enum class IntroButton { GET_STARTED, NEXT, START }

/** The notification question as its page shows it. */
enum class NotificationAnswer { NOT_ASKED, ON, OFF }

/**
 * Inputs that affect the notification preview's content: ignores timestamp-only saves
 * (`SavedLocation.updatedAt`) from background workers so the preview isn't rebuilt and re-inflated
 * while the pager is settling.
 */
data class NotificationPreviewKey(
    val latitude: Double,
    val longitude: Double,
    val name: String?,
    val countryCode: String?,
    val languageTag: String
)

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

    /** The bottom bar's button on [page]: Get started on the first page, Start on the last. */
    fun button(page: IntroPage): IntroButton = when (page) {
        IntroPage.WELCOME -> IntroButton.GET_STARTED
        IntroPage.READY -> IntroButton.START
        else -> IntroButton.NEXT
    }

    /** Whether the button works on page [index]: Start always, otherwise only toward a reachable page. */
    fun buttonEnabled(pages: List<IntroPage>, index: Int, reachable: Int): Boolean =
        pages[index] == IntroPage.READY || index < reachable - 1

    /** The language the welcome page's chip switches to: English from Arabic, Arabic from any other. */
    fun otherLanguage(currentLanguage: String): String = if (currentLanguage == ARABIC) ENGLISH else ARABIC

    private const val ARABIC = "ar"
    private const val ENGLISH = "en"

    /**
     * Height in dp of the wave drawn over the bottom of the pages, which each page also leaves free
     * below its content so it can scroll clear of it. On a phone held upright the wave keeps its drawn
     * shape (412 × 140, scaled to the width); in landscape, in wide windows and on short screens it is
     * flattened to at most [WAVE_MAX_DP] and a quarter of the page, so most of the page stays visible.
     */
    fun waveHeight(pageWidthDp: Float, pageHeightDp: Float): Float =
        minOf(pageWidthDp * WAVE_ASPECT, WAVE_MAX_DP, pageHeightDp * WAVE_MAX_SHARE).coerceAtLeast(0f)

    /**
     * The welcome page's room above the title, in dp: [WelcomeSpacing.NORMAL] when it fits on the
     * page with the title and the wave, otherwise a smaller top and gap and an icon shrunk (down to
     * 48 dp) so the title shows without scrolling (landscape, short screens, large text).
     */
    fun welcomeSpacing(pageHeightDp: Float, waveDp: Float, fontScale: Float): WelcomeSpacing {
        val title = WELCOME_TITLE_DP * fontScale
        val normal = WelcomeSpacing.NORMAL
        if (pageHeightDp >= normal.topDp + normal.iconDp + normal.gapDp + title + waveDp) return normal
        val icon = (pageHeightDp - waveDp - COMPACT_TOP_DP - COMPACT_GAP_DP - title)
            .coerceIn(MIN_ICON_DP, normal.iconDp)
        return WelcomeSpacing(topDp = COMPACT_TOP_DP, iconDp = icon, gapDp = COMPACT_GAP_DP)
    }

    /** The welcome title and its two-line subtitle at font scale 1.0, with a little air. */
    private const val WELCOME_TITLE_DP = 92f
    private const val COMPACT_TOP_DP = 16f
    private const val COMPACT_GAP_DP = 16f
    private const val MIN_ICON_DP = 48f

    /** The wave drawable's height over its width. */
    private const val WAVE_ASPECT = 140f / 412f
    private const val WAVE_MAX_DP = 140f
    private const val WAVE_MAX_SHARE = 0.25f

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
