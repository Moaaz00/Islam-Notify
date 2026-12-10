package com.islamnotify.location.presentation

import java.util.Locale

/**
 * Which language a "place, country" line is written in. Pure logic (no Android calls), so it is
 * unit-tested on the JVM.
 */
object PlaceLabelLanguage {

    /**
     * The locale to write the whole line in when the saved name is in another language than the
     * screen ([uiLocale]), or null to write it in the screen's language as usual.
     *
     * A name stays in its old language after the app's language changes, until it is looked up
     * again. Writing the country and the comma in the screen's language meanwhile would give a
     * mixed line ("Khairat ،مصر"), so the line follows the name instead ("Khairat, Egypt").
     * A missing or unreadable tag (names saved by older versions) keeps the screen's language.
     */
    fun foreignNameLocale(uiLocale: Locale, nameLanguageTag: String?): Locale? {
        val tag = nameLanguageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val nameLocale = Locale.forLanguageTag(tag)
        // "und" and unreadable tags come back without a language.
        if (nameLocale.language.isEmpty()) return null
        val sameLanguage = nameLocale.language == uiLocale.language
        // A script only tells two locales apart when both name one (zh-Hant vs zh-Hans).
        val sameScript = nameLocale.script.isEmpty() || uiLocale.script.isEmpty() ||
            nameLocale.script == uiLocale.script
        return if (sameLanguage && sameScript) null else nameLocale
    }
}
