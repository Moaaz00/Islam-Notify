package com.islamnotify.location.presentation.access

import com.islamnotify.common.domain.PermissionOutcome
import com.islamnotify.location.domain.model.AutomaticLocationResult
import com.islamnotify.location.domain.model.LocationData
import com.islamnotify.location.domain.model.LocationFailureCause
import com.islamnotify.location.presentation.access.LocationAccessState.BLOCKED
import com.islamnotify.location.presentation.access.LocationAccessState.DENIED
import com.islamnotify.location.presentation.access.LocationAccessState.FINDING
import com.islamnotify.location.presentation.access.LocationAccessState.IDLE
import com.islamnotify.location.presentation.access.LocationAccessState.NOT_FOUND
import com.islamnotify.location.presentation.access.LocationAccessState.OFF
import org.junit.Assert.assertEquals
import org.junit.Test

class LocationAccessMachineTest {

    @Test
    fun `next step follows what stands in the way`() {
        assertEquals(LocationAccessStep.REQUEST_PERMISSION, LocationAccessMachine.nextStep(LocationFailureCause.PERMISSION_DENIED, blocked = false))
        assertEquals(LocationAccessStep.ASK_THEN_SETTINGS, LocationAccessMachine.nextStep(LocationFailureCause.PERMISSION_DENIED, blocked = true))
        assertEquals(LocationAccessStep.TURN_ON_LOCATION, LocationAccessMachine.nextStep(LocationFailureCause.GPS_DISABLED, blocked = false))
        assertEquals(LocationAccessStep.FIND, LocationAccessMachine.nextStep(null, blocked = false))
        assertEquals(LocationAccessStep.FIND, LocationAccessMachine.nextStep(LocationFailureCause.GENERIC_ERROR, blocked = false))
    }

    @Test
    fun `a refusal shows Not allowed, a block shows Blocked, a dismissal changes nothing`() {
        assertEquals(DENIED, LocationAccessMachine.afterRefusal(PermissionOutcome.DENIED, IDLE))
        assertEquals(BLOCKED, LocationAccessMachine.afterRefusal(PermissionOutcome.BLOCKED, DENIED))
        assertEquals(IDLE, LocationAccessMachine.afterRefusal(PermissionOutcome.DISMISSED, IDLE))
        assertEquals(NOT_FOUND, LocationAccessMachine.afterRefusal(PermissionOutcome.DISMISSED, NOT_FOUND))
    }

    @Test
    fun `finding ends in its own state`() {
        assertEquals(IDLE, LocationAccessMachine.afterFind(AutomaticLocationResult.Found(LocationData(30.0, 31.0, "Cairo", "EG", 0L))))
        assertEquals(IDLE, LocationAccessMachine.afterFind(AutomaticLocationResult.Superseded))
        assertEquals(OFF, LocationAccessMachine.afterFind(AutomaticLocationResult.Failed(LocationFailureCause.GPS_DISABLED)))
        assertEquals(DENIED, LocationAccessMachine.afterFind(AutomaticLocationResult.Failed(LocationFailureCause.PERMISSION_DENIED)))
        assertEquals(NOT_FOUND, LocationAccessMachine.afterFind(AutomaticLocationResult.Failed(LocationFailureCause.GENERIC_ERROR)))
    }

    private fun resting(current: LocationAccessState, problem: LocationFailureCause?, rationale: Boolean = false, blocked: Boolean = false) =
        LocationAccessMachine.resting(current, problem, rationale, blocked)

    @Test
    fun `a block or an earlier refusal shows when the screen opens`() {
        assertEquals(BLOCKED, resting(IDLE, LocationFailureCause.PERMISSION_DENIED, blocked = true))
        assertEquals(DENIED, resting(IDLE, LocationFailureCause.PERMISSION_DENIED, rationale = true))
        assertEquals(IDLE, resting(IDLE, LocationFailureCause.PERMISSION_DENIED))
    }

    @Test
    fun `location off shows only after the user declined to turn it on`() {
        assertEquals(IDLE, resting(IDLE, LocationFailureCause.GPS_DISABLED))
        assertEquals(OFF, resting(OFF, LocationFailureCause.GPS_DISABLED))
        assertEquals(IDLE, resting(DENIED, LocationFailureCause.GPS_DISABLED))
    }

    @Test
    fun `problems fixed outside the app clear`() {
        assertEquals(IDLE, resting(OFF, null))
        assertEquals(IDLE, resting(DENIED, null))
        assertEquals(IDLE, resting(BLOCKED, null))
        assertEquals(IDLE, resting(BLOCKED, LocationFailureCause.PERMISSION_DENIED, rationale = false, blocked = false))
    }

    @Test
    fun `not found stays until the next try, finding is never interrupted`() {
        assertEquals(NOT_FOUND, resting(NOT_FOUND, null))
        assertEquals(FINDING, resting(FINDING, LocationFailureCause.PERMISSION_DENIED, blocked = true))
    }

    @Test
    fun `settings open only when a request made while blocked is refused without a dialog`() {
        assertEquals(true, LocationAccessMachine.opensSettingsAfter(PermissionOutcome.BLOCKED, askedWhileBlocked = true))
        // "Ask every time" was picked in settings: Android asked, the user answered.
        assertEquals(false, LocationAccessMachine.opensSettingsAfter(PermissionOutcome.DENIED, askedWhileBlocked = true))
        assertEquals(false, LocationAccessMachine.opensSettingsAfter(PermissionOutcome.GRANTED, askedWhileBlocked = true))
        // A normal request that ends blocked shows Blocked; the user taps Settings themselves.
        assertEquals(false, LocationAccessMachine.opensSettingsAfter(PermissionOutcome.BLOCKED, askedWhileBlocked = false))
    }
}
