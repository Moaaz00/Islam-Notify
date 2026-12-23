package com.islamnotify.qibla.presentation

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Pure, framework-free responsive layout math for the Stage 4 Qibla screen shell.
 *
 * Kept free of Android runtime APIs so every viewport size (`320×568`, `360×640`, `412×915`)
 * and font scale (`1.0f`–`1.5f`) can be verified directly in JVM unit tests.
 */
object QiblaLayoutMath {
    /** Horizontal padding applied on each side of the rounded Qibla sheet. */
    const val SHEET_HORIZONTAL_PADDING_DP: Float = 16f

    /** Diameter overhead added to the circular lens for the rotating True North cardinal ring. */
    const val CARDINAL_RING_EXTRA_DP: Float = 40f

    /** Vertical stage height overhead outside the circular lens (top pointer + cardinal ring). */
    const val STAGE_HEIGHT_EXTRA_DP: Float = 44f

    /** Minimum breathing room kept between the outer cardinal ring and the sheet edge on each side. */
    const val MIN_RING_SIDE_CLEARANCE_DP: Float = 10f

    const val MIN_LENS_SIZE_DP: Float = 176f
    const val MAX_LENS_SIZE_DP: Float = 272f

    const val MIN_PAN_PIN_MAP_HEIGHT_DP: Float = 220f
    const val MAX_PAN_PIN_MAP_HEIGHT_DP: Float = 380f

    /** Sheet width below which the two primary/secondary action buttons stack vertically. */
    const val BUTTON_STACK_WIDTH_THRESHOLD_DP: Float = 330f

    /** Font scale at or above which action buttons stack vertically to avoid label truncation. */
    const val BUTTON_STACK_FONT_SCALE_THRESHOLD: Float = 1.25f

    /**
     * Computes the circular map lens diameter in `dp` so the outer [computeCardinalRingSizeDp]
     * always fits inside the sheet's padded inner width with side clearance.
     */
    fun computeLensSizeDp(
        sheetWidthDp: Float,
        sheetHeightDp: Float,
    ): Float {
        val innerWidth = (sheetWidthDp - 2f * SHEET_HORIZONTAL_PADDING_DP).coerceAtLeast(0f)
        val widthBound = innerWidth - CARDINAL_RING_EXTRA_DP - 2f * MIN_RING_SIDE_CLEARANCE_DP
        val heightBound = sheetHeightDp * 0.44f
        return minOf(widthBound, heightBound).coerceIn(MIN_LENS_SIZE_DP, MAX_LENS_SIZE_DP)
    }

    /**
     * Computes the expanded North-up Pan/Pin map rectangle height in `dp`, keeping room for the
     * search bar, satellite toggle, action buttons, and attribution footer on short screens.
     */
    fun computePanPinMapHeightDp(sheetHeightDp: Float): Float =
        (sheetHeightDp * 0.48f).coerceIn(MIN_PAN_PIN_MAP_HEIGHT_DP, MAX_PAN_PIN_MAP_HEIGHT_DP)

    /** Outer diameter of the rotating `TrueNorthCardinalRing` in `dp`. */
    fun computeCardinalRingSizeDp(lensSizeDp: Float): Float = lensSizeDp + CARDINAL_RING_EXTRA_DP

    /** Total height of the circular lens + ring + top pointer stage `Box` in `dp`. */
    fun computeStageHeightDp(lensSizeDp: Float): Float = lensSizeDp + STAGE_HEIGHT_EXTRA_DP

    /**
     * Returns `true` when action buttons should stack vertically instead of sharing a 2-column row.
     */
    fun shouldStackActionButtons(
        sheetWidthDp: Float,
        fontScale: Float,
    ): Boolean = sheetWidthDp < BUTTON_STACK_WIDTH_THRESHOLD_DP ||
        fontScale >= BUTTON_STACK_FONT_SCALE_THRESHOLD

    fun computeLensSize(sheetWidth: Dp, sheetHeight: Dp): Dp =
        computeLensSizeDp(sheetWidth.value, sheetHeight.value).dp
}
