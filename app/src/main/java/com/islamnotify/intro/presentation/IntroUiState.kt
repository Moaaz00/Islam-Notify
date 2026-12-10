package com.islamnotify.intro.presentation

import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.common.domain.PermissionHistory
import com.islamnotify.location.domain.model.SavedLocation

/** The saved place and the calculation method its times use (null when it can't be read). */
data class IntroPlace(val location: SavedLocation, val method: CalculationMethod?)

data class IntroUiState(
    /** Fixed when the intro starts. */
    val pages: List<IntroPage>,
    /** False until the saved place is read: the pager waits, so a restored page isn't cut off. */
    val loaded: Boolean = false,
    val place: IntroPlace? = null,
    /** When "Use my location" was last tapped in this intro (epoch millis), or null. */
    val automaticTappedAt: Long? = null,
    val notificationAnswer: NotificationAnswer = NotificationAnswer.NOT_ASKED,
    /** Tells a blocked notification question (the button opens Android's settings) from a new one. */
    val notificationHistory: PermissionHistory = PermissionHistory.NEVER_REFUSED,
    /** The Azan sound, for the Ready page; null until read. */
    val azanSound: AlarmSound? = null
)
