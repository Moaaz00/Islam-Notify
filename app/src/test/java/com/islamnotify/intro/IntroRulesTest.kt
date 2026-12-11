package com.islamnotify.intro

import com.islamnotify.common.domain.PermissionOutcome
import com.islamnotify.intro.presentation.IntroButton
import com.islamnotify.intro.presentation.IntroPage
import com.islamnotify.intro.presentation.IntroRules
import com.islamnotify.intro.presentation.LocationWay
import com.islamnotify.intro.presentation.NotificationAnswer
import com.islamnotify.intro.presentation.NotificationPreviewKey
import com.islamnotify.intro.presentation.WelcomeSpacing
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.presentation.access.LocationAccessState
import com.islamnotify.location.presentation.settings.LocationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroRulesTest {

    @Test
    fun `android 13 and later ask for notifications while they are not allowed`() {
        assertEquals(IntroPage.entries, IntroRules.pages(sdkInt = 33, notificationsAllowed = false))
        assertEquals(IntroPage.entries, IntroRules.pages(sdkInt = 36, notificationsAllowed = false))
    }

    @Test
    fun `no notification page when already allowed or on android 12 and older`() {
        val withoutQuestion = listOf(IntroPage.WELCOME, IntroPage.FEATURES, IntroPage.LOCATION, IntroPage.READY)
        assertEquals(withoutQuestion, IntroRules.pages(sdkInt = 33, notificationsAllowed = true))
        assertEquals(withoutQuestion, IntroRules.pages(sdkInt = 32, notificationsAllowed = false))
        assertEquals(withoutQuestion, IntroRules.pages(sdkInt = 24, notificationsAllowed = true))
    }

    @Test
    fun `pages after the location page open only once a place is saved`() {
        val pages = IntroRules.pages(sdkInt = 34, notificationsAllowed = false)
        assertEquals(3, IntroRules.reachablePages(pages, placeSaved = false))
        assertEquals(5, IntroRules.reachablePages(pages, placeSaved = true))
        val shortPages = IntroRules.pages(sdkInt = 30, notificationsAllowed = true)
        assertEquals(3, IntroRules.reachablePages(shortPages, placeSaved = false))
        assertEquals(4, IntroRules.reachablePages(shortPages, placeSaved = true))
    }

    @Test
    fun `the button reads get started, next, then start`() {
        assertEquals(IntroButton.GET_STARTED, IntroRules.button(IntroPage.WELCOME))
        assertEquals(IntroButton.NEXT, IntroRules.button(IntroPage.FEATURES))
        assertEquals(IntroButton.NEXT, IntroRules.button(IntroPage.LOCATION))
        assertEquals(IntroButton.NEXT, IntroRules.button(IntroPage.NOTIFICATIONS))
        assertEquals(IntroButton.START, IntroRules.button(IntroPage.READY))
    }

    @Test
    fun `next is off on the location page until a place is saved`() {
        val pages = IntroRules.pages(sdkInt = 34, notificationsAllowed = false)
        val location = pages.indexOf(IntroPage.LOCATION)
        val before = IntroRules.reachablePages(pages, placeSaved = false)
        assertTrue(IntroRules.buttonEnabled(pages, 0, before))
        assertTrue(IntroRules.buttonEnabled(pages, 1, before))
        assertFalse(IntroRules.buttonEnabled(pages, location, before))
        val after = IntroRules.reachablePages(pages, placeSaved = true)
        assertTrue(IntroRules.buttonEnabled(pages, location, after))
        assertTrue(IntroRules.buttonEnabled(pages, pages.indexOf(IntroPage.NOTIFICATIONS), after))
        assertTrue(IntroRules.buttonEnabled(pages, pages.lastIndex, after))
    }

    @Test
    fun `the language chip switches between arabic and english`() {
        assertEquals("en", IntroRules.otherLanguage("ar"))
        assertEquals("ar", IntroRules.otherLanguage("en"))
        assertEquals("ar", IntroRules.otherLanguage("fr"))
    }

    @Test
    fun `use my location is tried until a city is chosen after it`() {
        assertFalse(IntroRules.tryingAutomatic(automaticTappedAt = null, savedMode = null, savedAt = null))
        assertTrue(IntroRules.tryingAutomatic(1_000, savedMode = null, savedAt = null))
        assertTrue(IntroRules.tryingAutomatic(1_000, LocationMode.AUTOMATIC, savedAt = 2_000))
        // A city chosen before the tap: the tap is the last choice.
        assertTrue(IntroRules.tryingAutomatic(1_000, LocationMode.CHOSEN_CITY, savedAt = 500))
        // A city chosen after it: the city wins.
        assertFalse(IntroRules.tryingAutomatic(1_000, LocationMode.CHOSEN_CITY, savedAt = 1_500))
    }

    @Test
    fun `the way being tried is marked, otherwise the saved one`() {
        assertNull(IntroRules.selectedWay(tryingAutomatic = false, savedMode = null))
        assertEquals(LocationWay.AUTOMATIC, IntroRules.selectedWay(tryingAutomatic = true, savedMode = null))
        assertEquals(LocationWay.AUTOMATIC, IntroRules.selectedWay(true, LocationMode.CHOSEN_CITY))
        assertEquals(LocationWay.CITY, IntroRules.selectedWay(false, LocationMode.CHOSEN_CITY))
        assertEquals(LocationWay.AUTOMATIC, IntroRules.selectedWay(false, LocationMode.AUTOMATIC))
    }

    @Test
    fun `problems show only while use my location is tried`() {
        assertNull(IntroRules.locationStatus(LocationAccessState.BLOCKED, tryingAutomatic = false))
        assertNull(IntroRules.locationStatus(LocationAccessState.DENIED, tryingAutomatic = false))
        assertEquals(LocationStatus.BLOCKED, IntroRules.locationStatus(LocationAccessState.BLOCKED, tryingAutomatic = true))
        assertEquals(LocationStatus.NOT_ALLOWED, IntroRules.locationStatus(LocationAccessState.DENIED, true))
        assertEquals(LocationStatus.OFF, IntroRules.locationStatus(LocationAccessState.OFF, true))
        assertEquals(LocationStatus.NOT_FOUND, IntroRules.locationStatus(LocationAccessState.NOT_FOUND, true))
        assertNull(IntroRules.locationStatus(LocationAccessState.IDLE, true))
    }

    @Test
    fun `finding always shows`() {
        assertEquals(LocationStatus.FINDING, IntroRules.locationStatus(LocationAccessState.FINDING, tryingAutomatic = false))
        assertEquals(LocationStatus.FINDING, IntroRules.locationStatus(LocationAccessState.FINDING, tryingAutomatic = true))
    }

    @Test
    fun `only a grant turns notifications on`() {
        assertEquals(NotificationAnswer.ON, IntroRules.afterRequest(PermissionOutcome.GRANTED))
        assertEquals(NotificationAnswer.OFF, IntroRules.afterRequest(PermissionOutcome.DENIED))
        assertEquals(NotificationAnswer.OFF, IntroRules.afterRequest(PermissionOutcome.BLOCKED))
        assertEquals(NotificationAnswer.OFF, IntroRules.afterRequest(PermissionOutcome.DISMISSED))
    }

    @Test
    fun `a change made in android settings shows when the page comes back`() {
        assertEquals(NotificationAnswer.ON, IntroRules.afterCheck(NotificationAnswer.OFF, granted = true))
        assertEquals(NotificationAnswer.ON, IntroRules.afterCheck(NotificationAnswer.NOT_ASKED, granted = true))
        assertEquals(NotificationAnswer.OFF, IntroRules.afterCheck(NotificationAnswer.ON, granted = false))
        assertEquals(NotificationAnswer.NOT_ASKED, IntroRules.afterCheck(NotificationAnswer.NOT_ASKED, granted = false))
        assertEquals(NotificationAnswer.OFF, IntroRules.afterCheck(NotificationAnswer.OFF, granted = false))
    }

    @Test
    fun `the wave keeps its shape on a phone held upright`() {
        // 1080 × 2340 px at 440 dpi: 393 dp wide, about 625 dp of page between the top bar and the button bar.
        assertEquals(393f * 140f / 412f, IntroRules.waveHeight(pageWidthDp = 393f, pageHeightDp = 625f), 0.01f)
    }

    @Test
    fun `the wave takes at most a quarter of a short page`() {
        // Landscape on the same phone: 753 dp wide, about 240 dp of page (the old wave was 256 dp, the whole page).
        assertEquals(60f, IntroRules.waveHeight(pageWidthDp = 753f, pageHeightDp = 240f), 0.01f)
        // A 360 × 640 dp phone with the 3-button bar: about 440 dp of page, about 420 at font scale 2.0.
        assertEquals(110f, IntroRules.waveHeight(pageWidthDp = 360f, pageHeightDp = 440f), 0.01f)
        assertEquals(105f, IntroRules.waveHeight(pageWidthDp = 360f, pageHeightDp = 420f), 0.01f)
    }

    @Test
    fun `the wave is never taller than 140 dp`() {
        assertEquals(140f, IntroRules.waveHeight(pageWidthDp = 900f, pageHeightDp = 1000f), 0.01f)
        assertEquals(140f, IntroRules.waveHeight(pageWidthDp = 1280f, pageHeightDp = 600f), 0.01f)
    }

    @Test
    fun `at least three quarters of the page stay clear of the wave`() {
        for (width in listOf(320f, 360f, 393f, 600f, 753f, 1280f)) {
            for (height in listOf(0f, 180f, 240f, 420f, 625f, 1000f)) {
                val wave = IntroRules.waveHeight(width, height)
                assertTrue("$width × $height: $wave", wave >= 0f && wave <= height * 0.25f + 0.01f)
            }
        }
    }

    @Test
    fun `the welcome page keeps its spacing where it fits`() {
        // Upright phones: 393 × 625 dp of page with a 133 dp wave, and 360 × 440 dp with a 110 dp wave.
        assertEquals(WelcomeSpacing.NORMAL, IntroRules.welcomeSpacing(pageHeightDp = 625f, waveDp = 133f, fontScale = 1f))
        assertEquals(WelcomeSpacing.NORMAL, IntroRules.welcomeSpacing(pageHeightDp = 440f, waveDp = 110f, fontScale = 1f))
    }

    @Test
    fun `on a short page the welcome title shows without scrolling`() {
        // Landscape: about 240 dp of page with a 60 dp wave and a 92 dp two-line title block.
        val landscape = IntroRules.welcomeSpacing(pageHeightDp = 240f, waveDp = 60f, fontScale = 1f)
        assertEquals(WelcomeSpacing(topDp = 16f, iconDp = 56f, gapDp = 16f), landscape)
        assertTrue(landscape.topDp + landscape.iconDp + landscape.gapDp + 92f + 60f <= 240f)
    }

    @Test
    fun `the welcome icon never shrinks below 48 dp`() {
        assertEquals(48f, IntroRules.welcomeSpacing(pageHeightDp = 200f, waveDp = 50f, fontScale = 2f).iconDp, 0.01f)
    }

    @Test
    fun `large text on a small phone shrinks the welcome icon to fit above the wave`() {
        // 360 × 640 dp at font scale 2.0: about 420 dp of page, a 105 dp wave, a 184 dp title block.
        assertEquals(
            WelcomeSpacing(topDp = 16f, iconDp = 99f, gapDp = 16f),
            IntroRules.welcomeSpacing(pageHeightDp = 420f, waveDp = 105f, fontScale = 2f)
        )
    }

    @Test
    fun `notification preview key ignores timestamp changes but changes with place or language`() {
        val base = NotificationPreviewKey(30.0444, 31.2357, "Cairo", "EG", "en")
        assertEquals(base, NotificationPreviewKey(30.0444, 31.2357, "Cairo", "EG", "en"))
        assertFalse(base == base.copy(name = null))
        assertFalse(base == base.copy(countryCode = "SA"))
        assertFalse(base == base.copy(languageTag = "ar"))
    }
}
