package com.islamnotify.qibla.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QiblaLayoutMathTest {

    private fun sheetHeightFor(screenHeightDp: Float): Float =
        screenHeightDp - 24f /* status bar */ - 68f /* header */

    @Test
    fun `cardinal ring fits inside inner sheet width with clearance across phone sizes`() {
        val viewports = listOf(
            320f to sheetHeightFor(568f), // compact iPhone SE-class
            320f to sheetHeightFor(700f), // narrow tall
            360f to sheetHeightFor(640f), // classic compact Android
            360f to sheetHeightFor(800f), // standard Android
            412f to sheetHeightFor(915f), // large Pixel-class
        )

        for ((sheetWidth, sheetHeight) in viewports) {
            val lens = QiblaLayoutMath.computeLensSizeDp(sheetWidth, sheetHeight)
            val ring = QiblaLayoutMath.computeCardinalRingSizeDp(lens)
            val innerWidth = sheetWidth - 2f * QiblaLayoutMath.SHEET_HORIZONTAL_PADDING_DP

            assertTrue("lens ($lens) below min for ${sheetWidth}x$sheetHeight", lens >= QiblaLayoutMath.MIN_LENS_SIZE_DP)
            assertTrue("lens ($lens) above max for ${sheetWidth}x$sheetHeight", lens <= QiblaLayoutMath.MAX_LENS_SIZE_DP)
            assertTrue(
                "ring ($ring) exceeds inner width ($innerWidth) minus clearance on ${sheetWidth}x$sheetHeight",
                ring <= innerWidth - 2f * QiblaLayoutMath.MIN_RING_SIDE_CLEARANCE_DP + 1e-3f,
            )
            assertTrue(
                "stage height must exceed cardinal ring diameter",
                QiblaLayoutMath.computeStageHeightDp(lens) > ring,
            )
        }
    }

    @Test
    fun `expected lens diameters on 320x568, 360x640, and 412x915`() {
        val smallLens = QiblaLayoutMath.computeLensSizeDp(320f, sheetHeightFor(568f))
        assertEquals(209.44f, smallLens, 0.1f)
        assertTrue(QiblaLayoutMath.computeCardinalRingSizeDp(smallLens) <= 288f - 20f)

        val compactLens = QiblaLayoutMath.computeLensSizeDp(360f, sheetHeightFor(640f))
        assertEquals(241.12f, compactLens, 0.1f)
        assertTrue(QiblaLayoutMath.computeCardinalRingSizeDp(compactLens) <= 328f - 20f)

        val largeLens = QiblaLayoutMath.computeLensSizeDp(412f, sheetHeightFor(915f))
        assertEquals(272f, largeLens, 0.01f)
    }

    @Test
    fun `action buttons stack on narrow widths or large font scales`() {
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(320f, 1.0f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(329f, 1.0f))
        assertFalse(QiblaLayoutMath.shouldStackActionButtons(360f, 1.0f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(360f, 1.3f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(412f, 1.5f))
        assertFalse(QiblaLayoutMath.shouldStackActionButtons(412f, 1.0f))
    }

    @Test
    fun `pan pin map height stays within bounds across phone heights`() {
        val small = QiblaLayoutMath.computePanPinMapHeightDp(sheetHeightFor(568f))
        val compact = QiblaLayoutMath.computePanPinMapHeightDp(sheetHeightFor(640f))
        val tall = QiblaLayoutMath.computePanPinMapHeightDp(sheetHeightFor(915f))

        assertTrue(small in QiblaLayoutMath.MIN_PAN_PIN_MAP_HEIGHT_DP..QiblaLayoutMath.MAX_PAN_PIN_MAP_HEIGHT_DP)
        assertTrue(compact in QiblaLayoutMath.MIN_PAN_PIN_MAP_HEIGHT_DP..QiblaLayoutMath.MAX_PAN_PIN_MAP_HEIGHT_DP)
        assertTrue(tall in QiblaLayoutMath.MIN_PAN_PIN_MAP_HEIGHT_DP..QiblaLayoutMath.MAX_PAN_PIN_MAP_HEIGHT_DP)
        assertTrue(tall >= compact && compact >= small)
    }
}
