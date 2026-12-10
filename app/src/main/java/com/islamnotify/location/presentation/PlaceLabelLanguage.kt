package com.islamnotify.location.presentation

import java.util.Locale

/**
 * Which language a "place, country" line is written in, so it never mixes scripts. Pure logic (no
 * Android calls), so it is unit-tested on the JVM.
 */
object PlaceLabelLanguage {

    /**
     * The locale to write the whole line in, or null to write it in the screen's language
     * ([uiLocale]) as usual.
     *
     * A place name doesn't always come in the screen's language: a saved name stays in its old
     * language after the app's language changes (until it is looked up again), and the geocoder
     * answers some places in another language than the one asked ("الدقي قسم" for an English lookup
     * in Cairo). The country and the comma in the screen's language would then give a mixed line
     * ("Khairat ،مصر"). So:
     * - [name] in the same script as [countryInUi] (the country in the screen's language), or
     *   either without letters: the screen's language ("الدقي قسم، مصر").
     * - Otherwise the language of [nameLanguageTag], when the country's name in it ([countryIn])
     *   is in the name's script ("Khairat, Egypt").
     * - Otherwise, with [latinFallback], English for a Latin-script name. Without it (names saved
     *   by older versions, with no tag), or for another script, the screen's language.
     */
    fun lineLocale(
        uiLocale: Locale,
        name: String,
        countryInUi: String?,
        nameLanguageTag: String?,
        countryIn: (Locale) -> String?,
        latinFallback: Boolean
    ): Locale? {
        val nameScript = mainScript(name) ?: return null
        val uiScript = countryInUi?.let(::mainScript) ?: return null
        if (nameScript == uiScript) return null
        val tagLocale = nameLanguageTag?.trim()?.takeIf { it.isNotEmpty() }?.let(Locale::forLanguageTag)
            // "und" and unreadable tags come back without a language.
            ?.takeIf { it.language.isNotEmpty() && it.language != uiLocale.language }
        if (tagLocale != null && countryIn(tagLocale)?.let(::mainScript) == nameScript) return tagLocale
        return if (latinFallback && nameScript == Character.UnicodeScript.LATIN) Locale.ENGLISH else null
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
