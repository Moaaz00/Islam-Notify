package com.islamnotify.common

import androidx.annotation.Keep
import kotlinx.serialization.Serializable

object Screen {
    @Keep @Serializable object Main
    @Keep @Serializable data object Settings

    // ===== Prayer Alarms =====
    /** The Alarms tab. */
    @Keep @Serializable data object Alarms

    /**
     * Add / edit an alarm. [id] 0 = new alarm of [kind] ("PRAYER" or "FIXED"), optionally
     * pre-filled from a quick-start [preset] (an AlarmPreset name).
     */
    @Keep @Serializable data class AlarmEdit(
        val id: Long = 0,
        val kind: String = "PRAYER",
        val preset: String? = null
    )

    // ===== Calendar =====
    @Keep @Serializable data object Calendar

    // ===== Qibla =====
    @Keep @Serializable data object Qibla

    // ===== Location ===== (destinations in com.islamnotify.location.presentation.locationGraph)
    /** Choose a city; "Use this city" saves it and goes back to the opener. */
    @Keep @Serializable data object CitySearch

    /**
     * Today's times for an earlier place (a Recent chip), then "Use this city" as in [CitySearch].
     * Make it with com.islamnotify.location.presentation.placePreview(place).
     */
    @Keep @Serializable data class PlacePreview(
        val name: String,
        val countryCode: String? = null,
        val latitude: Double,
        val longitude: Double,
        val languageTag: String? = null
    )

    /** The location page (Settings › Location and the status cards): the same content as the home sheet. */
    @Keep @Serializable data object LocationSettings

    // ===== Intro ===== (IntroActivity's own NavHost, with locationGraph for "Choose a city")
    /** The intro's pages. */
    @Keep @Serializable data object Intro

    // ===== Athkar ===== (destinations in com.islamnotify.athkar.presentation.athkarGraph)
    @Keep @Serializable data object Athkar
    @Keep @Serializable data class AthkarList(val listId: Long)
    @Keep @Serializable data class AthkarEdit(val listId: Long)
    @Keep @Serializable data object AthkarOccasions
}