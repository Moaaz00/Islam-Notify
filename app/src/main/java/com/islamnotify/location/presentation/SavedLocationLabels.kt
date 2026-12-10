package com.islamnotify.location.presentation

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.core.text.BidiFormatter
import com.islamnotify.R
import com.islamnotify.location.data.CitySearchPolicy
import com.islamnotify.location.domain.model.CityCandidate
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.SavedLocation
import java.text.NumberFormat
import java.util.IllformedLocaleException
import java.util.Locale
import kotlin.math.abs

/**
 * The place as shown to the user, in [context]'s language: "Cairo", or with [withCountry]
 * "Cairo, Egypt"; the coordinates while no name is known. The name is direction-isolated, so a
 * Latin name inside Arabic text (or the reverse) keeps its punctuation and digits in place.
 *
 * While the name is still in another language (the app's language changed and the place has not
 * been looked up again yet), the country line is written in the name's language, never mixed: see
 * [PlaceLabelLanguage.foreignNameLocale].
 *
 * Pass a context in the app's language (an activity's, or AppUtils.getLocalizedContext()).
 */
fun SavedLocation.label(context: Context, withCountry: Boolean): String {
    val locale = context.resources.configuration.locales[0]
    val bidi = BidiFormatter.getInstance(locale)
    val placeName = name?.takeIf { it.isNotBlank() }?.trim()
        ?: return bidi.unicodeWrap(coordinatesLabel(context, locale))
    if (!withCountry) return bidi.unicodeWrap(placeName)

    val countryInUi = countryDisplayName(countryCode, locale) ?: return bidi.unicodeWrap(placeName)
    val nameLocale = PlaceLabelLanguage.foreignNameLocale(locale, nameLanguageTag, placeName, countryInUi)
    val country = if (nameLocale == null) countryInUi else countryDisplayName(countryCode, nameLocale) ?: countryInUi
    if (nameLocale == null) {
        return context.getString(R.string.location_place_with_country, bidi.unicodeWrap(placeName), country)
    }
    val nameConfiguration = Configuration(context.resources.configuration).apply { setLocale(nameLocale) }
    val line = context.createConfigurationContext(nameConfiguration).getString(
        R.string.location_place_with_country,
        BidiFormatter.getInstance(nameLocale).unicodeWrap(placeName),
        country
    )
    return bidi.unicodeWrap(line)
}

/**
 * "Alexandria, Egypt": a place from the city search or the recent list, in [context]'s language.
 * The country comes from [countryCode] like everywhere else, or [fallbackCountryName] without one.
 */
fun placeLabel(context: Context, name: String, countryCode: String?, fallbackCountryName: String? = null): String {
    val locale = context.resources.configuration.locales[0]
    val bidi = BidiFormatter.getInstance(locale)
    val country = countryDisplayName(countryCode, locale) ?: fallbackCountryName?.takeIf { it.isNotBlank() }?.trim()
    val placeName = bidi.unicodeWrap(name.trim())
    return if (country == null) {
        placeName
    } else {
        context.getString(R.string.location_place_with_country, placeName, bidi.unicodeWrap(country))
    }
}

/** The line under a search result ("Virginia, United States"), or null when there is nothing to add. */
fun CityCandidate.areaLabel(context: Context): String? {
    val locale = context.resources.configuration.locales[0]
    val bidi = BidiFormatter.getInstance(locale)
    val country = countryDisplayName(countryCode, locale) ?: countryName
    val parts = CitySearchPolicy.areaParts(name, adminArea, country).map { bidi.unicodeWrap(it) }
    return when (parts.size) {
        0 -> null
        1 -> parts[0]
        else -> context.getString(R.string.city_search_area, parts[0], parts[1])
    }
}

/** "Automatic" / "Chosen city". */
@StringRes
fun LocationMode.labelRes(): Int = when (this) {
    LocationMode.AUTOMATIC -> R.string.location_mode_automatic
    LocationMode.CHOSEN_CITY -> R.string.location_mode_chosen_city
}

/** The country's name in [locale], or null when the code is missing or unknown. */
private fun countryDisplayName(countryCode: String?, locale: Locale): String? {
    val code = countryCode?.takeIf { it.length == 2 } ?: return null
    val region = try {
        Locale.Builder().setRegion(code).build()
    } catch (_: IllformedLocaleException) {
        return null
    }
    val name = region.getDisplayCountry(locale)
    // An unknown code comes back unchanged.
    return name.takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) }
}

private fun SavedLocation.coordinatesLabel(context: Context, locale: Locale): String {
    val format = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }
    val latitudeText = context.getString(
        if (latitude >= 0) R.string.location_latitude_north else R.string.location_latitude_south,
        format.format(abs(latitude))
    )
    val longitudeText = context.getString(
        if (longitude >= 0) R.string.location_longitude_east else R.string.location_longitude_west,
        format.format(abs(longitude))
    )
    return context.getString(R.string.location_coordinates, latitudeText, longitudeText)
}
