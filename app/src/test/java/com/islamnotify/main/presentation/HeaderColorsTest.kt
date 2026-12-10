package com.islamnotify.main.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeaderColorsTest {

    private fun argb(rgb: Int) = (0xFF shl 24) or rgb

    // The themes' backgroundGradient stops and onHeader / bg_alpha, copied from ui/theme/Theme.kt.
    private data class ThemeSample(val stops: List<Int>, val onHeader: Int, val silhouetteAlpha: Float)

    private val white = argb(0xFFFFFF)
    private val darkOn = argb(0xE2E3DA)

    private val themes = mapOf(
        "GREEN_LIGHT" to ThemeSample(listOf(0x85A05F, 0x5E7756, 0x3F5F36, 0x3F5F36, 0x2C4430).map(::argb), white, .05f),
        "GREEN_DARK" to ThemeSample(listOf(0x506039, 0x364431, 0x1E2E1A, 0x1E2E1A, 0x121C14).map(::argb), darkOn, .03f),
        "BLUE_LIGHT" to ThemeSample(listOf(0x5EA0B8, 0x51729A, 0x375983, 0x375983, 0x363871).map(::argb), white, .05f),
        "BLUE_DARK" to ThemeSample(listOf(0x326071, 0x2E4158, 0x1B2B3F, 0x1B2B3F, 0x16172F).map(::argb), darkOn, .03f),
        "BROWN_LIGHT" to ThemeSample(listOf(0xB89056, 0x95654B, 0x7C4B32, 0x7C4B32, 0x642E31).map(::argb), white, .05f),
        "BROWN_DARK" to ThemeSample(listOf(0x705630, 0x553A2B, 0x3C2418, 0x3C2418, 0x2B1315).map(::argb), darkOn, .03f),
        "YELLOW_LIGHT" to ThemeSample(listOf(0xA99826, 0x856D23, 0x6A5417, 0x6A5417, 0x623217).map(::argb), white, .05f),
        "YELLOW_DARK" to ThemeSample(listOf(0x665C17, 0x4C3E14, 0x33280B, 0x33280B, 0x29140A).map(::argb), darkOn, .03f),
        "RED_LIGHT" to ThemeSample(listOf(0xCF0E2E, 0x6D0827, 0x45041A, 0x45041A, 0x2A031F).map(::argb), white, .05f),
        "RED_DARK" to ThemeSample(listOf(0x980A21, 0x650824, 0x3E0417, 0x3E0417, 0x2A031F).map(::argb), darkOn, .03f),
        "PINK_LIGHT" to ThemeSample(listOf(0xE58BAC, 0xC9347B, 0x9F2361, 0x9F2361, 0x6D1A63).map(::argb), white, .05f),
        "PINK_DARK" to ThemeSample(listOf(0xA82655, 0x741E47, 0x501130, 0x501130, 0x2F0B2B).map(::argb), darkOn, .03f),
    )

    @Test
    fun `the gradient runs stop 0, stop 1 at 78 percent, and 28 percent towards stop 2 at the edge`() {
        val green = themes.getValue("GREEN_LIGHT").stops
        val stops = HeaderColors.gradientStops(green)
        assertEquals(listOf(0f, 0.78f, 1f), stops.map { it.first })
        assertEquals(argb(0x85A05F), stops[0].second)
        assertEquals(argb(0x5E7756), stops[1].second)
        // Measured on the emulator at the list's edge before the change: #56704D (rounding aside).
        assertEquals(argb(0x55704D), stops[2].second)
        assertEquals(stops[2].second, HeaderColors.endColor(green))
    }

    @Test
    fun `every theme has the stops the rule needs and gets its own end colour`() {
        val expectedEnds = mapOf(
            "GREEN_LIGHT" to 0x55704D, "GREEN_DARK" to 0x2F3E2B, "BLUE_LIGHT" to 0x4A6B94, "BLUE_DARK" to 0x293B51,
            "BROWN_LIGHT" to 0x8E5E44, "BROWN_DARK" to 0x4E3426, "YELLOW_LIGHT" to 0x7D6620, "YELLOW_DARK" to 0x453811,
            "RED_LIGHT" to 0x620723, "RED_DARK" to 0x5A0720, "PINK_LIGHT" to 0xBD2F74, "PINK_DARK" to 0x6A1A41,
        )
        themes.forEach { (name, theme) ->
            assertTrue("$name needs 3+ stops", theme.stops.size >= 3)
            assertEquals(name, argb(expectedEnds.getValue(name)), HeaderColors.endColor(theme.stops))
        }
    }

    @Test
    fun `short gradients fall back to their last colour`() {
        val one = listOf(argb(0x123456))
        assertEquals(listOf(one[0], one[0], one[0]), HeaderColors.gradientStops(one).map { it.second })
        val two = listOf(argb(0x000000), argb(0xFFFFFF))
        assertEquals(argb(0xFFFFFF), HeaderColors.endColor(two))
    }

    @Test
    fun `colour lookup interpolates between stops and clamps outside them`() {
        val stops = listOf(0f to argb(0x000000), 0.5f to argb(0x646464), 1f to argb(0xC8C8C8))
        assertEquals(argb(0x000000), HeaderColors.colorAt(stops, -1f))
        assertEquals(argb(0x323232), HeaderColors.colorAt(stops, 0.25f))
        assertEquals(argb(0x646464), HeaderColors.colorAt(stops, 0.5f))
        assertEquals(argb(0x969696), HeaderColors.colorAt(stops, 0.75f))
        assertEquals(argb(0xC8C8C8), HeaderColors.colorAt(stops, 2f))
    }

    @Test
    fun `contrast ratio matches WCAG reference values`() {
        assertEquals(21.0, HeaderColors.contrastRatio(argb(0x000000), argb(0xFFFFFF)), 0.01)
        assertEquals(1.0, HeaderColors.contrastRatio(argb(0x777777), argb(0x777777)), 0.001)
        assertEquals(4.48, HeaderColors.contrastRatio(argb(0x777777), argb(0xFFFFFF)), 0.01)
    }

    @Test
    fun `countdown keeps 90 percent only where that still reaches 4,5 to 1`() {
        val alphas = themes.mapValues { (_, t) -> HeaderColors.countdownAlpha(t.stops, t.onHeader, t.silhouetteAlpha) }
        // Dark themes and the deep Red Light have room to spare.
        listOf("GREEN_DARK", "BLUE_DARK", "BROWN_DARK", "YELLOW_DARK", "RED_DARK", "PINK_DARK", "RED_LIGHT").forEach {
            assertEquals(it, HeaderColors.COUNTDOWN_ALPHA, alphas.getValue(it))
        }
        // The other light themes measure about 4.0:1 at 90 % on the lightest spot the line can sit on.
        listOf("GREEN_LIGHT", "BLUE_LIGHT", "BROWN_LIGHT", "YELLOW_LIGHT", "PINK_LIGHT").forEach {
            assertEquals(it, 1f, alphas.getValue(it))
        }
    }

    @Test
    fun `at full opacity every theme's countdown reaches 4,5 to 1`() {
        themes.forEach { (name, t) ->
            val gradient = HeaderColors.colorAt(HeaderColors.gradientStops(t.stops), HeaderColors.COUNTDOWN_MIN_POSITION)
            val background = HeaderColors.lerpArgb(gradient, white, t.silhouetteAlpha)
            assertTrue(name, HeaderColors.contrastRatio(t.onHeader, background) >= HeaderColors.MIN_CONTRAST)
        }
    }

    @Test
    fun `deep accent colour uses stop 2 and exceeds 4,5 to 1 contrast on every theme's onHeader`() {
        themes.forEach { (name, t) ->
            val deep = HeaderColors.deepAccentColor(t.stops)
            assertEquals(name, t.stops[2], deep)
            assertTrue(name, HeaderColors.contrastRatio(deep, t.onHeader) >= HeaderColors.MIN_CONTRAST)
        }
        assertEquals(argb(0x112233), HeaderColors.deepAccentColor(listOf(argb(0x112233))))
    }
}
