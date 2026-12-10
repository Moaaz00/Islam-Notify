package com.islamnotify.location.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class PlaceLabelLanguageTest {

    private val arabic = Locale.forLanguageTag("ar-EG")
    private val english = Locale.forLanguageTag("en-US")

    private fun countryIn(code: String): (Locale) -> String? =
        { locale -> Locale.Builder().setRegion(code).build().getDisplayCountry(locale) }

    /** As label() calls it: saved names, no Latin fallback. */
    private fun saved(ui: Locale, name: String, tag: String?, code: String = "EG") =
        PlaceLabelLanguage.lineLocale(ui, name, countryIn(code)(ui), tag, countryIn(code), latinFallback = false)

    /** As placeLabel() and areaLabel() call it: with the Latin fallback. */
    private fun listed(ui: Locale, name: String, tag: String?, code: String = "EG") =
        PlaceLabelLanguage.lineLocale(ui, name, countryIn(code)(ui), tag, countryIn(code), latinFallback = true)

    @Test
    fun latinNameOnArabicScreen_followsItsTag() {
        assertEquals("en", saved(arabic, "Khairat", "en-US")?.language)
        assertEquals("en", listed(arabic, "Khairat", "en")?.language)
    }

    @Test
    fun arabicNameOnEnglishScreen_followsItsTag() {
        assertEquals("ar", saved(english, "خيرت", "ar")?.language)
    }

    /** The geocoder answered an English lookup in Arabic (seen for Dokki, Cairo, on 2026-12-10). */
    @Test
    fun nameInTheScreensScript_keepsTheScreensLanguage_whateverItWasAskedIn() {
        assertNull(saved(arabic, "الدقي قسم", "en-US"))
        assertNull(listed(english, "Dokki", "ar"))
        // Same script, other language: nothing is mixed.
        assertNull(listed(Locale.FRENCH, "Cairo", "en"))
    }

    @Test
    fun noUsableTag_savedNamesKeepTheScreensLanguage_listedLatinNamesGoEnglish() {
        for (tag in listOf(null, "", "  ", "und", "not a tag!")) {
            assertNull("tag '$tag'", saved(arabic, "Khairat", tag))
            assertEquals("tag '$tag'", Locale.ENGLISH, listed(arabic, "Khairat", tag))
        }
    }

    /** City search results carry the search language, which is the screen's: no help for the line. */
    @Test
    fun tagInTheScreensLanguage_isNoHelp() {
        assertNull(saved(arabic, "Khairat", "ar"))
        assertEquals(Locale.ENGLISH, listed(arabic, "Alexandria Governorate", "ar"))
    }

    @Test
    fun tagWhoseScriptIsNotTheNames_isNotUsed() {
        assertNull(listed(arabic, "Москва", "en", code = "RU"))
        assertEquals("ru", listed(arabic, "Москва", "ru", code = "RU")?.language)
    }

    @Test
    fun withoutLettersOrCountry_theScreensLanguage() {
        assertNull(listed(arabic, "123", "en"))
        assertNull(PlaceLabelLanguage.lineLocale(arabic, "Khairat", null, "en", { null }, latinFallback = true))
    }

    @Test
    fun mainScript_isTheScriptOfMostLetters() {
        assertEquals(Character.UnicodeScript.ARABIC, PlaceLabelLanguage.mainScript("الدقي قسم"))
        assertEquals(Character.UnicodeScript.LATIN, PlaceLabelLanguage.mainScript("Egypt, 2"))
        // Direction marks and punctuation don't count.
        assertEquals(Character.UnicodeScript.ARABIC, PlaceLabelLanguage.mainScript("⁨مصر⁩،"))
        assertNull(PlaceLabelLanguage.mainScript("123 - ،"))
    }
}
