package com.islamnotify.location.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class PlaceLabelLanguageTest {

    private val arabic = Locale.forLanguageTag("ar-EG")
    private val english = Locale.forLanguageTag("en-US")

    @Test
    fun englishNameOnArabicScreen_isWrittenInEnglish() {
        assertEquals("en", PlaceLabelLanguage.foreignNameLocale(arabic, "en-US")?.language)
    }

    @Test
    fun arabicNameOnEnglishScreen_isWrittenInArabic() {
        assertEquals("ar", PlaceLabelLanguage.foreignNameLocale(english, "ar")?.language)
    }

    @Test
    fun sameLanguage_followsTheScreen_whateverTheRegion() {
        assertNull(PlaceLabelLanguage.foreignNameLocale(arabic, "ar-EG"))
        assertNull(PlaceLabelLanguage.foreignNameLocale(arabic, "ar"))
        assertNull(PlaceLabelLanguage.foreignNameLocale(english, "en-GB"))
    }

    @Test
    fun missingOrUnreadableTag_keepsTheScreensLanguage() {
        assertNull(PlaceLabelLanguage.foreignNameLocale(arabic, null))
        assertNull(PlaceLabelLanguage.foreignNameLocale(arabic, ""))
        assertNull(PlaceLabelLanguage.foreignNameLocale(arabic, "  "))
        assertNull(PlaceLabelLanguage.foreignNameLocale(arabic, "und"))
        assertNull(PlaceLabelLanguage.foreignNameLocale(arabic, "not a tag!"))
    }

    @Test
    fun script_countsOnlyWhenBothSidesNameOne() {
        val traditional = Locale.forLanguageTag("zh-Hant-TW")
        assertEquals("Hans", PlaceLabelLanguage.foreignNameLocale(traditional, "zh-Hans-CN")?.script)
        assertNull(PlaceLabelLanguage.foreignNameLocale(traditional, "zh-TW"))
        assertNull(PlaceLabelLanguage.foreignNameLocale(Locale.forLanguageTag("zh-CN"), "zh-Hans-CN"))
    }
}
