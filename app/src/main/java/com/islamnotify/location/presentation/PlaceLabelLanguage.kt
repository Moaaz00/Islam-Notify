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
     *
     * [nameLanguageTag] is the language the name was asked in, not always the one it came in: the
     * geocoder answers some places in the local language whatever was asked ("الدقي قسم" for an
     * English lookup in Cairo). So the screen's language is kept when [name] is written in the same
     * script as [countryInUi], the country's name in the screen's language: "الدقي قسم، مصر" on an
     * Arabic screen. A missing or unreadable tag (names saved by older versions) also keeps it.
     */
    fun foreignNameLocale(uiLocale: Locale, nameLanguageTag: String?, name: String, countryInUi: String?): Locale? {
        val tag = nameLanguageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val nameLocale = Locale.forLanguageTag(tag)
        // "und" and unreadable tags come back without a language.
        if (nameLocale.language.isEmpty()) return null
        val sameLanguage = nameLocale.language == uiLocale.language
        // A script only tells two locales apart when both name one (zh-Hant vs zh-Hans).
        val sameScript = nameLocale.script.isEmpty() || uiLocale.script.isEmpty() ||
            nameLocale.script == uiLocale.script
        if (sameLanguage && sameScript) return null
        val nameScript = mainScript(name)
        if (nameScript != null && nameScript == countryInUi?.let(::mainScript)) return null
        return nameLocale
    }

    /** The script most of [text]'s letters are written in, or null when it has no letters. */
    fun mainScript(text: String): Character.UnicodeScript? {
        val counts = HashMap<Character.UnicodeScript, Int>()
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            if (Character.isLetter(codePoint)) {
                val script = Character.UnicodeScript.of(codePoint)
                if (script != Character.UnicodeScript.COMMON && script != Character.UnicodeScript.INHERITED) {
                    counts[script] = (counts[script] ?: 0) + 1
                }
            }
            i += Character.charCount(codePoint)
        }
        return counts.maxByOrNull { it.value }?.key
    }
}
