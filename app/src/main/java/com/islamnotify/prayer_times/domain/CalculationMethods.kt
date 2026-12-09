package com.islamnotify.prayer_times.domain

import com.batoulapps.adhan2.CalculationMethod

/** The calculation method the app picks automatically for a place. */
object CalculationMethods {

    /**
     * The method for an ISO 3166 country code (upper case, as the location code saves it).
     * Countries without their own entry, and an unknown country, use the Muslim World League.
     */
    fun forCountry(countryCode: String?): CalculationMethod = when (countryCode) {
        "SA" -> CalculationMethod.UMM_AL_QURA
        "US", "CA" -> CalculationMethod.NORTH_AMERICA
        "GB" -> CalculationMethod.MOON_SIGHTING_COMMITTEE
        "EG", "SD" -> CalculationMethod.EGYPTIAN
        "PK", "IN", "BD", "AF" -> CalculationMethod.KARACHI
        "TR" -> CalculationMethod.TURKEY
        "SG" -> CalculationMethod.SINGAPORE
        "AE" -> CalculationMethod.DUBAI
        "KW" -> CalculationMethod.KUWAIT
        "QA" -> CalculationMethod.QATAR
        else -> CalculationMethod.MUSLIM_WORLD_LEAGUE
    }
}
