package com.islamnotify.location.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class PlaceLabelLanguageTest {

    private val arabic = Locale.forLanguageTag("ar-EG")
    private val english = Locale.forLanguageTag("en-US")

    private fun lineLocale(ui: Locale, tag: String?, name: String, countryInUi: String?) =
        PlaceLabelLanguage.foreignNameLocale(ui, tag, name, countryInUi)

    @Test
    fun englishNameOnArabicScreen_isWrittenInEnglish() {
        assertEquals("en", lineLocale(arabic, "en-US", "Khairat", "مصر")?.language)
    }

    @Test
    fun arabicNameOnEnglishScreen_isWrittenInArabic() {
        assertEquals("ar", lineLocale(english, "ar", "خيرت", "Egypt")?.language)
    }

    /** The geocoder answered an English lookup in Arabic (seen for Dokki, Cairo, on 2026-12-10). */
    @Test
    fun nameInTheScreensScript_followsTheScreen_whateverItWasAskedIn() {
        assertNull(lineLocale(arabic, "en-US", "الدقي قسم", "مصر"))
        assertNull(lineLocale(english, "ar", "Dokki", "Egypt"))
        // Same script, other language: no mixed script, so the screen's language.
        assertNull(lineLocale(Locale.FRENCH, "en", "Cairo", "Égypte"))
    }

    @Test
    fun sameLanguage_followsTheScreen_whateverTheRegion() {
        assertNull(lineLocale(arabic, "ar-EG", "Khairat", "مصر"))
        assertNull(lineLocale(arabic, "ar", "Khairat", "مصر"))
        assertNull(lineLocale(english, "en-GB", "خيرت", "Egypt"))
    }

    @Test
    fun missingOrUnreadableTag_keepsTheScreensLanguage() {
        for (tag in listOf(null, "", "  ", "und", "not a tag!")) {
            assertNull("tag '$tag'", lineLocale(arabic, tag, "Khairat", "مصر"))
        }
    }

    @Test
    fun withoutLettersToCompare_theTagDecides() {
        assertEquals("en", lineLocale(arabic, "en", "6th of October", null)?.language)
        assertEquals("en", lineLocale(arabic, "en", "123", "مصر")?.language)
    }

    @Test
    fun script_countsOnlyWhenBothSidesNameOne() {
        val traditional = Locale.forLanguageTag("zh-Hant-TW")
        assertEquals("Hans", lineLocale(traditional, "zh-Hans-CN", "Beijing", "中國")?.script)
        assertNull(lineLocale(traditional, "zh-TW", "Beijing", "中國"))
        assertNull(lineLocale(Locale.forLanguageTag("zh-CN"), "zh-Hans-CN", "Beijing", "中国"))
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
