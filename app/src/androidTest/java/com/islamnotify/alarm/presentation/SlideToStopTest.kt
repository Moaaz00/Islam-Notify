package com.islamnotify.alarm.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Slide to stop" must call onStop exactly once, as soon as the finger is released past the
 * threshold — not after the settle animation. (It used to wait for an animation that late drag
 * steps could cancel, so on a slow phone the alarm silently kept ringing.)
 */
@RunWith(AndroidJUnit4::class)
class SlideToStopTest {

    @get:Rule
    val rule = createComposeRule()

    private var stops = 0

    private fun show(direction: LayoutDirection = LayoutDirection.Ltr) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(Modifier.width(360.dp).background(Color.Black)) {
                    SlideToStop(label = LABEL, fontFamily = FontFamily.Default, onStop = { stops++ })
                }
            }
        }
    }

    /** Swipes from the thumb's resting place toward the end, [fraction] of the way (0..1). */
    private fun slide(fraction: Float, rtl: Boolean = false) {
        rule.onNodeWithContentDescription(LABEL).performTouchInput {
            val thumbCenter = 29.dp.toPx() // padding 5 dp + half of the 48 dp thumb
            val y = height / 2f
            val startX = if (rtl) width - thumbCenter else thumbCenter
            val travel = (width - 2 * thumbCenter) * fraction
            val endX = if (rtl) startX - travel else startX + travel
            swipe(start = Offset(startX, y), end = Offset(endX, y), durationMillis = 300)
        }
    }

    @Test
    fun releaseAtTheEnd_stopsOnce_beforeTheSettleAnimationRuns() {
        show()
        rule.mainClock.autoAdvance = false // animations can't progress; drag handling still runs
        slide(1f)
        rule.waitForIdle()
        assertEquals("onStop must not wait for the settle animation", 1, stops)

        rule.mainClock.advanceTimeBy(2_000) // let the animation finish: no second call
        rule.waitForIdle()
        assertEquals(1, stops)
    }

    @Test
    fun partialSlide_doesNotStop() {
        show()
        slide(0.5f)
        rule.waitForIdle()
        assertEquals(0, stops)
    }

    @Test
    fun rightToLeft_slideTowardTheStartOfTheScreen_stops() {
        show(LayoutDirection.Rtl)
        slide(1f, rtl = true)
        rule.waitForIdle()
        assertEquals(1, stops)
    }

    @Test
    fun rightToLeft_slidingTheWrongWay_doesNotStop() {
        show(LayoutDirection.Rtl)
        rule.onNodeWithContentDescription(LABEL).performTouchInput {
            swipe(start = Offset(width - 29.dp.toPx(), height / 2f), end = Offset(width.toFloat(), height / 2f), durationMillis = 300)
        }
        rule.waitForIdle()
        assertEquals(0, stops)
    }

    @Test
    fun screenReaderAction_stops() {
        show()
        rule.onNodeWithContentDescription(LABEL).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(1, stops)
    }

    private companion object {
        const val LABEL = "Slide to stop"
    }
}
