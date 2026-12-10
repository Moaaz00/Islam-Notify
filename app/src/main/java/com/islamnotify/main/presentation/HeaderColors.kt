package com.islamnotify.main.presentation

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Colour rules of the home header, on plain ARGB ints so they can be tested on the JVM.
 *
 * The header draws its theme's `backgroundGradient` over its own height (status bar included):
 * stop 0 at the top, stop 1 at [STOP_1_POSITION], and at the bottom edge a colour [END_MIX] of the
 * way from stop 1 to stop 2. That end colour is what users saw at the list's edge before the
 * header got shorter, so it is also the screen's colour below the header (behind the sheet's
 * rounded corners).
 */
internal object HeaderColors {

    const val STOP_1_POSITION = 0.78f
    const val END_MIX = 0.28f

    /**
     * The countdown line's centre as a fraction of the header's height at the default font size and
     * with no status bar: (8 + 48 + 12 + 20 + 52 + 2 + 10) / 190 dp. A status bar or a larger font
     * moves it further down, onto darker colours. A font smaller than the default moves it up a
     * little (about 0.79 at 85 %), which doesn't change the 90 % / 100 % decision for any theme.
     */
    const val COUNTDOWN_MIN_POSITION = 152f / 190f

    const val COUNTDOWN_ALPHA = 0.9f
    const val MIN_CONTRAST = 4.5

    /** Smoked-glass fill (black) and hairline (white) opacities shared by header controls. */
    const val CONTROL_FILL_ALPHA = 0.16f
    const val CONTROL_HAIRLINE_ALPHA = 0.18f

    /** Deep theme colour (stop 2) for high-contrast labels drawn on top of `onHeader` surfaces. */
    fun deepAccentColor(themeStops: List<Int>): Int {
        require(themeStops.isNotEmpty()) { "a theme gradient needs at least one colour" }
        return themeStops[minOf(2, themeStops.lastIndex)]
    }

    /** (position, colour) stops for the header gradient. */
    fun gradientStops(themeStops: List<Int>): List<Pair<Float, Int>> {
        require(themeStops.isNotEmpty()) { "a theme gradient needs at least one colour" }
        val top = themeStops[0]
        val middle = themeStops.getOrElse(1) { top }
        val end = endColor(themeStops)
        return listOf(0f to top, STOP_1_POSITION to middle, 1f to end)
    }

    /** The header's bottom colour; also the screen's colour below the header. */
    fun endColor(themeStops: List<Int>): Int {
        require(themeStops.isNotEmpty()) { "a theme gradient needs at least one colour" }
        val middle = themeStops.getOrElse(1) { themeStops[0] }
        val next = themeStops.getOrElse(2) { middle }
        return lerpArgb(middle, next, END_MIX)
    }

    /** The gradient's colour at [position] (0 = top, 1 = bottom edge), interpolated in sRGB like the brush. */
    fun colorAt(stops: List<Pair<Float, Int>>, position: Float): Int {
        val p = position.coerceIn(0f, 1f)
        val upper = stops.indexOfFirst { it.first >= p }
        if (upper <= 0) return stops.first().second
        val (startPos, startColor) = stops[upper - 1]
        val (endPos, endColor) = stops[upper]
        val span = endPos - startPos
        return if (span <= 0f) endColor else lerpArgb(startColor, endColor, (p - startPos) / span)
    }

    /**
     * Opacity of the countdown text: [COUNTDOWN_ALPHA] unless that falls below [MIN_CONTRAST]
     * against the lightest background the line can sit on, then fully opaque. The silhouette
     * ([silhouetteAlpha] of white) is counted as covering the line, which is the worst case.
     */
    fun countdownAlpha(themeStops: List<Int>, onHeader: Int, silhouetteAlpha: Float): Float {
        val gradient = colorAt(gradientStops(themeStops), COUNTDOWN_MIN_POSITION)
        val background = lerpArgb(gradient, WHITE, silhouetteAlpha)
        val text = lerpArgb(background, onHeader, COUNTDOWN_ALPHA)
        return if (contrastRatio(text, background) >= MIN_CONTRAST) COUNTDOWN_ALPHA else 1f
    }

    /** WCAG 2 contrast ratio of two opaque colours. */
    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun relativeLuminance(argb: Int): Double {
        fun channel(value: Int): Double {
            val c = value / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(argb shr 16 and 0xFF) +
            0.7152 * channel(argb shr 8 and 0xFF) +
            0.0722 * channel(argb and 0xFF)
    }

    /** Straight sRGB interpolation of two opaque colours; the result is opaque. */
    fun lerpArgb(from: Int, to: Int, fraction: Float): Int {
        fun channel(shift: Int): Int {
            val a = from shr shift and 0xFF
            val b = to shr shift and 0xFF
            return (a + (b - a) * fraction).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private const val WHITE = 0xFFFFFFFF.toInt()
}
