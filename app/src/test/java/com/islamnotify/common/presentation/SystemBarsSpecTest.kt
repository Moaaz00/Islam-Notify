package com.islamnotify.common.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemBarsSpecTest {

    @Test
    fun `status icons are white on a coloured header in every theme`() {
        listOf(true, false).forEach { dark ->
            assertFalse(SystemBarsSpec.of(34, coloredHeader = true, darkTheme = dark, lightBottom = true).darkStatusIcons)
        }
    }

    @Test
    fun `status icons are dark only on a plain screen in a light theme`() {
        assertTrue(SystemBarsSpec.of(34, coloredHeader = false, darkTheme = false, lightBottom = true).darkStatusIcons)
        assertFalse(SystemBarsSpec.of(34, coloredHeader = false, darkTheme = true, lightBottom = false).darkStatusIcons)
    }

    @Test
    fun `from API 26 a light bottom gets dark navigation icons and no scrim`() {
        listOf(26, 29, 34, 35, 36).forEach { sdk ->
            val spec = SystemBarsSpec.of(sdk, coloredHeader = true, darkTheme = false, lightBottom = true)
            assertTrue(spec.darkNavigationIcons)
            assertEquals(SystemBarsSpec.TRANSPARENT, spec.navigationBarColor)
        }
    }

    @Test
    fun `on API 24 and 25 a light bottom gets the dark scrim behind white icons`() {
        listOf(24, 25).forEach { sdk ->
            val spec = SystemBarsSpec.of(sdk, coloredHeader = true, darkTheme = false, lightBottom = true)
            assertFalse(spec.darkNavigationIcons)
            assertEquals(SystemBarsSpec.DARK_SCRIM, spec.navigationBarColor)
        }
    }

    @Test
    fun `a dark bottom gets white navigation icons and no scrim on every API`() {
        listOf(24, 25, 26, 34, 36).forEach { sdk ->
            val spec = SystemBarsSpec.of(sdk, coloredHeader = false, darkTheme = true, lightBottom = false)
            assertFalse(spec.darkNavigationIcons)
            assertEquals(SystemBarsSpec.TRANSPARENT, spec.navigationBarColor)
        }
    }
}
