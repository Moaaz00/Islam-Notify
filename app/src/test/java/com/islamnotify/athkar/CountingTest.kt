package com.islamnotify.athkar

import com.islamnotify.athkar.domain.Counting
import com.islamnotify.athkar.domain.Counting.TapResult
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.RewardLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountingTest {

    private val ten = RewardLevel(10, "reward of ten", null, null)
    private val hundred = RewardLevel(100, "reward of hundred", null, null)

    private fun item(target: Int, levels: List<RewardLevel> = emptyList()) = ListItem(
        id = 1, position = 0, sectionKey = null, dhikrId = "x", title = "t", text = "t", translation = null,
        target = target, virtue = null, virtueEn = null, reference = null,
        hadiths = emptyList(), levels = levels, prayers = emptySet()
    )

    @Test
    fun ordinaryDhikrIsDoneOnlyAtTarget() {
        val s = Counting.state(3, emptyList(), 2)
        assertEquals(3, s.ringTarget)
        assertFalse(s.isDone)
        assertTrue(Counting.state(3, emptyList(), 3).isDone)
        assertTrue(Counting.state(3, emptyList(), 3).isComplete)
    }

    @Test
    fun tieredDhikrRingsTowardTheNextLevel() {
        val before = Counting.state(100, listOf(ten, hundred), 7)
        assertEquals(10, before.ringTarget)
        assertNull(before.reachedLevel)
        assertEquals(ten, before.nextLevel)
        assertFalse(before.isDone)

        val atTen = Counting.state(100, listOf(ten, hundred), 10)
        assertEquals(100, atTen.ringTarget)
        assertEquals(ten, atTen.reachedLevel)
        assertEquals(hundred, atTen.nextLevel)
        assertTrue("done for the list at the first level", atTen.isDone)
        assertFalse(atTen.isComplete)

        val end = Counting.state(100, listOf(ten, hundred), 100)
        assertEquals(hundred, end.reachedLevel)
        assertNull(end.nextLevel)
        assertTrue(end.isComplete)
    }

    @Test
    fun targetAboveLastLevelAddsAFinalStage() {
        assertEquals(listOf(10, 100, 200), Counting.stages(200, listOf(ten, hundred)))
        assertEquals(200, Counting.state(200, listOf(ten, hundred), 150).ringTarget)
    }

    @Test
    fun levelsAboveTargetAreIgnored() {
        assertEquals(listOf(10, 50), Counting.stages(50, listOf(ten, hundred)))
    }

    @Test
    fun countIsClamped() {
        assertEquals(0, Counting.state(3, emptyList(), -4).count)
        assertEquals(3, Counting.state(3, emptyList(), 9).count)
        assertEquals(1, Counting.state(0, emptyList(), 0).target)
    }

    @Test
    fun tapResults() {
        val tiered = item(100, listOf(ten, hundred))
        assertEquals(TapResult.COUNTED, Counting.tapResult(tiered, 8, 9))
        assertEquals(TapResult.LEVEL, Counting.tapResult(tiered, 9, 10))
        assertEquals(TapResult.COUNTED, Counting.tapResult(tiered, 10, 11))
        assertEquals(TapResult.COMPLETE, Counting.tapResult(tiered, 99, 100))
        assertEquals(TapResult.COMPLETE, Counting.tapResult(item(1), 0, 1))
        assertEquals(TapResult.COUNTED, Counting.tapResult(item(3), 1, 2))
    }
}
