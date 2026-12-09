package com.islamnotify.common.domain

import com.islamnotify.common.domain.PermissionAskRules.Answer
import com.islamnotify.common.domain.PermissionHistory.NEVER_REFUSED
import com.islamnotify.common.domain.PermissionHistory.REFUSED
import com.islamnotify.common.domain.PermissionHistory.UNKNOWN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionAskRulesTest {

    private fun request(granted: Boolean, rationale: Boolean, history: PermissionHistory) =
        PermissionAskRules.afterRequest(granted, rationale, history)

    @Test
    fun `allowing starts the history over`() {
        PermissionHistory.entries.forEach { history ->
            assertEquals(Answer(PermissionOutcome.GRANTED, NEVER_REFUSED), request(true, false, history))
        }
    }

    @Test
    fun `first refusal is a refusal, Android will ask again`() {
        assertEquals(Answer(PermissionOutcome.DENIED, REFUSED), request(false, true, NEVER_REFUSED))
    }

    @Test
    fun `second refusal on Android 11 and newer blocks`() {
        // After the first refusal the flag was true; Android drops it once it stops asking.
        assertEquals(Answer(PermissionOutcome.BLOCKED, REFUSED), request(false, false, REFUSED))
    }

    @Test
    fun `Don't ask again on Android 10 blocks`() {
        val first = request(false, true, NEVER_REFUSED)
        assertEquals(PermissionOutcome.DENIED, first.outcome)
        // The second dialog has the checkbox: ticked and refused, the flag goes false.
        assertEquals(PermissionOutcome.BLOCKED, request(false, false, first.history).outcome)
        // Refused again without the checkbox: still only a refusal.
        assertEquals(PermissionOutcome.DENIED, request(false, true, first.history).outcome)
    }

    @Test
    fun `closing the dialog with Back or a tap outside is not an answer`() {
        assertEquals(Answer(PermissionOutcome.DISMISSED, NEVER_REFUSED), request(false, false, NEVER_REFUSED))
    }

    @Test
    fun `a dismissal after one refusal stays a refusal, never a block`() {
        // The flag stays true when the second dialog is only closed.
        assertEquals(Answer(PermissionOutcome.DENIED, REFUSED), request(false, true, REFUSED))
    }

    @Test
    fun `an older version's user is never shown blocked before an attempt`() {
        assertFalse(PermissionAskRules.isBlocked(granted = false, rationale = false, history = UNKNOWN))
    }

    @Test
    fun `an older version's user refused for good is blocked after the first attempt`() {
        assertEquals(Answer(PermissionOutcome.BLOCKED, REFUSED), request(false, false, UNKNOWN))
    }

    @Test
    fun `an older version's user who refuses once more is a refusal`() {
        assertEquals(Answer(PermissionOutcome.DENIED, REFUSED), request(false, true, UNKNOWN))
    }

    @Test
    fun `blocked only when not granted, no rationale and refused before`() {
        assertTrue(PermissionAskRules.isBlocked(granted = false, rationale = false, history = REFUSED))
        assertFalse(PermissionAskRules.isBlocked(granted = false, rationale = true, history = REFUSED))
        assertFalse(PermissionAskRules.isBlocked(granted = true, rationale = false, history = REFUSED))
        assertFalse(PermissionAskRules.isBlocked(granted = false, rationale = false, history = NEVER_REFUSED))
    }

    @Test
    fun `a check remembers a refusal seen on resume and forgets it once allowed`() {
        assertEquals(REFUSED, PermissionAskRules.afterCheck(granted = false, rationale = true, history = NEVER_REFUSED))
        assertEquals(REFUSED, PermissionAskRules.afterCheck(granted = false, rationale = true, history = UNKNOWN))
        assertEquals(NEVER_REFUSED, PermissionAskRules.afterCheck(granted = true, rationale = false, history = REFUSED))
        assertEquals(NEVER_REFUSED, PermissionAskRules.afterCheck(granted = true, rationale = false, history = UNKNOWN))
        assertEquals(UNKNOWN, PermissionAskRules.afterCheck(granted = false, rationale = false, history = UNKNOWN))
        assertEquals(REFUSED, PermissionAskRules.afterCheck(granted = false, rationale = false, history = REFUSED))
    }
}
