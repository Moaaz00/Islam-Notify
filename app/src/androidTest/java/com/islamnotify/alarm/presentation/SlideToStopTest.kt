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
 * "Slide and hold to stop" must call onStop exactly once after sliding to the end and holding for
 * the full hold duration — never on an immediate release, and never after a short hold.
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
                    SlideToStop(
                        label = LABEL,
                        fontFamily = FontFamily.Default,
                        onStop = { stops++ },
                        holdDurationMs = HOLD_MS
                    )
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

    /** Slides to [fraction] and keeps the finger down for [holdMs] before releasing. */
    private fun slideAndHold(fraction: Float, holdMs: Long, rtl: Boolean = false) {
        rule.onNodeWithContentDescription(LABEL).performTouchInput {
            val thumbCenter = 29.dp.toPx()
            val y = height / 2f
            val startX = if (rtl) width - thumbCenter else thumbCenter
            val travel = (width - 2 * thumbCenter) * fraction
            val endX = if (rtl) startX - travel else startX + travel
            down(Offset(startX, y))
            val steps = 10
            for (step in 1..steps) {
                val t = step.toFloat() / steps
                moveTo(Offset(startX + (endX - startX) * t, y))
                advanceEventTime(20)
            }
        }
        rule.mainClock.advanceTimeBy(holdMs)
        rule.waitForIdle()
        rule.onNodeWithContentDescription(LABEL).performTouchInput {
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun immediateReleaseAtEnd_doesNotStop() {
        show()
        slide(1f)
        rule.mainClock.advanceTimeBy(HOLD_MS + 500)
        rule.waitForIdle()
        assertEquals(0, stops)
    }

    @Test
    fun shortHoldAtEnd_doesNotStop() {
        show()
        rule.mainClock.autoAdvance = false
        slideAndHold(1f, holdMs = HOLD_MS - 300)
        rule.mainClock.advanceTimeBy(HOLD_MS + 500)
        rule.waitForIdle()
        assertEquals(0, stops)
    }

    @Test
    fun slideAndFullHold_stopsOnce() {
        show()
        rule.mainClock.autoAdvance = false
        slideAndHold(1f, holdMs = HOLD_MS + 200)
        assertEquals("onStop must fire once the hold completes", 1, stops)

        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
        assertEquals(1, stops)
    }

    @Test
    fun dragBackBeforeHoldCompletes_doesNotStop() {
        show()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithContentDescription(LABEL).performTouchInput {
            val thumbCenter = 29.dp.toPx()
            val y = height / 2f
            val endX = width - thumbCenter
            down(Offset(thumbCenter, y))
            moveTo(Offset(endX, y))
            advanceEventTime(20)
        }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithContentDescription(LABEL).performTouchInput {
            moveTo(Offset(width * 0.4f, height / 2f))
            advanceEventTime(20)
        }
        rule.mainClock.advanceTimeBy(HOLD_MS + 500)
        rule.onNodeWithContentDescription(LABEL).performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(0, stops)
    }

    @Test
    fun partialSlide_doesNotStop() {
        show()
        slide(0.5f)
        rule.waitForIdle()
        assertEquals(0, stops)
    }

    @Test
    fun rightToLeft_slideAndHoldTowardStart_stops() {
        show(LayoutDirection.Rtl)
        rule.mainClock.autoAdvance = false
        slideAndHold(1f, holdMs = HOLD_MS + 200, rtl = true)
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
        const val LABEL = "Slide & hold to stop"
        const val HOLD_MS = 2_000L
    }
}
