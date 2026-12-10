package com.islamnotify.intro

import com.islamnotify.common.domain.PermissionOutcome
import com.islamnotify.intro.presentation.IntroPage
import com.islamnotify.intro.presentation.IntroRules
import com.islamnotify.intro.presentation.LocationWay
import com.islamnotify.intro.presentation.NotificationAnswer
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
}
