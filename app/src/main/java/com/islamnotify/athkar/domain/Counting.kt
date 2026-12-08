package com.islamnotify.athkar.domain

import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.RewardLevel

/**
 * Where one dhikr stands for a given count, including the incremental-reward levels.
 *
 * For an ordinary dhikr there is a single stage ([ListItem.target]). For a dhikr with reward
 * levels (e.g. 10 then 100) the stages are the level counts plus the target, and the dhikr already
 * counts as done for the list once the first stage is reached.
 */
data class CountState(
    val count: Int,
    val target: Int,
    /** The count the ring is currently filling toward. */
    val ringTarget: Int,
    /** The highest reward level reached so far, or null. */
    val reachedLevel: RewardLevel?,
    /** The next reward level still ahead, or null. */
    val nextLevel: RewardLevel?,
    /** True once the dhikr counts as done for the list's progress. */
    val isDone: Boolean,
    /** True once [target] is reached: nothing more to count. */
    val isComplete: Boolean
)

object Counting {

    /** Distinct ascending counts at which something happens: each level that fits, then the target. */
    fun stages(target: Int, levels: List<RewardLevel>): List<Int> =
        (levels.map { it.count }.filter { it in 1..target } + target).distinct().sorted()

    fun state(item: ListItem, count: Int): CountState = state(item.target, item.levels, count)

    fun state(target: Int, levels: List<RewardLevel>, count: Int): CountState {
        val safeTarget = target.coerceAtLeast(1)
        val clamped = count.coerceIn(0, safeTarget)
        val fitting = levels.filter { it.count in 1..safeTarget }.sortedBy { it.count }
        val stages = stages(safeTarget, fitting)
        return CountState(
            count = clamped,
            target = safeTarget,
            ringTarget = stages.firstOrNull { it > clamped } ?: safeTarget,
            reachedLevel = fitting.lastOrNull { it.count <= clamped },
            nextLevel = fitting.firstOrNull { it.count > clamped },
            isDone = clamped >= stages.first(),
            isComplete = clamped >= safeTarget
        )
    }

    /**
     * What a tap from [before] to [after] means for the reader.
     * [LEVEL] = a reward level was reached but there is more to count (stay on the page);
     * [COMPLETE] = the target was reached (move on).
     */
    enum class TapResult { COUNTED, LEVEL, COMPLETE }

    fun tapResult(item: ListItem, before: Int, after: Int): TapResult {
        val target = item.target.coerceAtLeast(1)
        if (after >= target && before < target) return TapResult.COMPLETE
        val crossedLevel = item.levels.any { it.count in (before + 1)..after && it.count < target }
        return if (crossedLevel) TapResult.LEVEL else TapResult.COUNTED
    }
}
