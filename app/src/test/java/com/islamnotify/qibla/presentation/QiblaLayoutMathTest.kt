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
        assertFalse(QiblaLayoutMath.shouldStackActionButtons(360f, 1.14f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(360f, 1.15f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(360f, 1.2f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(360f, 1.3f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(412f, 1.5f))
        assertFalse(QiblaLayoutMath.shouldStackActionButtons(412f, 1.0f))
        assertFalse(QiblaLayoutMath.shouldStackActionButtons(412f, 1.14f))
        assertTrue(QiblaLayoutMath.shouldStackActionButtons(412f, 1.15f))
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

    @Test
    fun `compass layout scales cleanly for short screens and up to 2_0x font scale without clipping`() {
        val viewports = listOf(
            Triple(320f, 400f, 1.0f), // tiny short screen
            Triple(360f, 470f, 1.0f), // classic compact 640dp phone with bottom nav
            Triple(360f, 580f, 1.0f), // standard 800dp phone
            Triple(412f, 690f, 1.0f), // large Pixel-class phone
            Triple(360f, 580f, 1.5f), // large accessibility text
            Triple(360f, 580f, 2.0f), // maximum Android 14+ accessibility text
            Triple(320f, 480f, 1.8f), // narrow + huge text
        )

        for ((width, height, scale) in viewports) {
            val isCompact = height < QiblaLayoutMath.COMPACT_HEIGHT_THRESHOLD_DP
            val stack = QiblaLayoutMath.shouldStackActionButtons(width, scale)
            val lens = QiblaLayoutMath.computeCompassLensSizeDp(width, height, scale)
            val cardHeight = QiblaLayoutMath.computeCompassGuidanceCardHeightDp(isCompact, stack, scale)
            val footerHeight = QiblaLayoutMath.computeCompassFooterHeightDp(stack, scale)
            val singleBtn = QiblaLayoutMath.computeCompassFooterButtonHeightDp(scale)

            assertTrue("lens $lens below min for ${width}x$height@$scale", lens >= QiblaLayoutMath.MIN_COMPASS_LENS_SIZE_DP)
            assertTrue("lens $lens above max for ${width}x$height@$scale", lens <= QiblaLayoutMath.MAX_LENS_SIZE_DP)
            assertTrue("button $singleBtn below 48dp touch target", singleBtn >= 48f)
            if (stack) {
                assertTrue("stacked footer $footerHeight must hold 2 buttons + gap", footerHeight >= singleBtn * 2f + 8f - 0.1f)
            }
            val minCopyRoom = (if (stack || scale >= 1.15f) 74f else 56f) * scale
            assertTrue(
                "card $cardHeight too tight for copy ($minCopyRoom) + footer ($footerHeight) at scale $scale",
                cardHeight >= minCopyRoom + footerHeight + 24f,
            )
        }

        // Standard 360x800 phone (sheet ~580dp) at 1.0x fits completely above the fold without scroll
        val standardLens = QiblaLayoutMath.computeCompassLensSizeDp(360f, 580f, 1.0f)
        val standardStage = QiblaLayoutMath.computeStageHeightDp(standardLens)
        val standardCard = QiblaLayoutMath.computeCompassGuidanceCardHeightDp(false, false, 1.0f)
        val totalStandard = 28f + 34f + standardStage + standardCard + 56f + 36f + 8f
        assertTrue("Standard 360x800 phone must fit above fold (was $totalStandard dp)", totalStandard <= 580f + 1f)
    }
}
