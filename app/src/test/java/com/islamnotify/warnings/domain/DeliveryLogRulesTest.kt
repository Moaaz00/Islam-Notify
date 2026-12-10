package com.islamnotify.warnings.domain

import com.islamnotify.warnings.domain.DeliveryRules.MINUTE_MS
import com.islamnotify.warnings.domain.StatusRules.DAY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ledger (how events change records) and the counting rules, through a small in-memory log. */
class DeliveryLogRulesTest {

    private val t0 = 1_800_000_000_000L
    private val fajr = DeliveryKey.sound("AZAN", "FAJR")
    private val dhuhr = DeliveryKey.sound("AZAN", "DHUHR")

    /** Applies ledger changes like the Room log does. */
    private inner class Log(var bootCount: Int = 1, var appVersion: Long = 1) {
        val records = mutableListOf<DeliveryRecord>()
        private var nextId = 1L

        /** Wall clock minus time since boot: constant until the clock is set. Booted 30 days before t0. */
        private var clockOffset = t0 - 30 * DAY_MS

        fun context(now: Long) = DeliveryContext(now, now - clockOffset, bootCount, appVersion)

        fun plan(key: DeliveryKey, dueAt: Long, now: Long, exact: Boolean = true) {
            val record = DeliveryRecord(
                0, key, dueAt, now, now - clockOffset, bootCount, appVersion, exact, DeliveryState.PENDING, null
            )
            apply(DeliveryLedger.planned(slot(key), record, now))
        }

        /**
         * The clock is set [by] this much. Only moves the clock: the change hook ([clockChanged])
         * is a separate step, so a test can let an alarm go off before it, or never run it.
         */
        fun setClock(by: Long) {
            clockOffset += by
        }

        fun cancel(key: DeliveryKey) = apply(DeliveryLedger.cancelled(slot(key)))

        fun cancelAll(source: DeliverySource) =
            apply(DeliveryLedger.cancelled(records.filter { it.key.source == source && it.state == DeliveryState.PENDING }))

        fun fire(key: DeliveryKey, now: Long, userChange: Boolean = false) =
            apply(DeliveryLedger.fired(slot(key), context(now), userChange))

        fun clockChanged(now: Long) =
            apply(DeliveryLedger.clockChanged(records.filter { it.state == DeliveryState.PENDING }, context(now)))

        fun delays(now: Long, sdkInt: Int = 34) = DeliveryRules.countedDelays(records, context(now), sdkInt)

        fun state(key: DeliveryKey, dueAt: Long) = records.last { it.key == key && it.dueAt == dueAt }.state

        private fun slot(key: DeliveryKey) = records.filter { it.key == key }

        private fun apply(change: LedgerChange) {
            change.updates.forEach { updated -> records[records.indexOfFirst { it.id == updated.id }] = updated }
            change.insert?.let { records += it.copy(id = nextId++) }
        }
    }

    // ------------------------------------------------------------------ on time / late / missed

    @Test
    fun onTime_isNotADelay() {
        val log = Log()
        log.plan(fajr, dueAt = t0, now = t0 - DAY_MS)
        log.fire(fajr, now = t0 + 30_000)
        assertEquals(DeliveryState.FIRED, log.state(fajr, t0))
        assertTrue(log.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun fiveMinutesLate_isADelay_justUnderIsNot() {
        val late = Log().apply { plan(fajr, t0, t0 - DAY_MS); fire(fajr, t0 + 5 * MINUTE_MS) }
        assertEquals(listOf(t0), late.delays(now = t0 + DAY_MS))
        val almost = Log().apply { plan(fajr, t0, t0 - DAY_MS); fire(fajr, t0 + 5 * MINUTE_MS - 1) }
        assertTrue(almost.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun neverWentOff_isADelayFiveMinutesAfterItsTime() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        assertTrue(log.delays(now = t0 + 5 * MINUTE_MS - 1).isEmpty())
        assertEquals(listOf(t0), log.delays(now = t0 + 5 * MINUTE_MS))
    }

    @Test
    fun replanningTheSameTime_changesNothing() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        log.plan(fajr, t0, t0 - 1_000)
        assertEquals(1, log.records.size)
    }

    @Test
    fun aLateFire_belongsToTheOverdueTime_evenAfterTheNextOneWasPlanned() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        // Tomorrow's Fajr is planned while today's still hasn't gone off.
        log.plan(fajr, t0 + DAY_MS, t0 + 10 * MINUTE_MS)
        assertEquals(DeliveryState.PENDING, log.state(fajr, t0))
        log.fire(fajr, now = t0 + 20 * MINUTE_MS)
        assertEquals(DeliveryState.FIRED, log.state(fajr, t0))
        assertEquals(DeliveryState.PENDING, log.state(fajr, t0 + DAY_MS))
        assertEquals(listOf(t0), log.delays(now = t0 + 30 * MINUTE_MS))
    }

    @Test
    fun aFireLongBeforeAnyTime_matchesNothing() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        log.fire(fajr, now = t0 - 2 * MINUTE_MS)
        assertEquals(DeliveryState.PENDING, log.state(fajr, t0))
        // Within a minute early still counts as that time.
        log.fire(fajr, now = t0 - 30_000)
        assertEquals(DeliveryState.FIRED, log.state(fajr, t0))
    }

    // ------------------------------------------------------------------ user changes (home-list)

    @Test
    fun staleAlarmSkippedAtFireTime_isAUserChange_neverADelay() {
        // AlarmReceiver's guard: the prayer's sound changed, the alarm went off and was skipped.
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        log.fire(fajr, now = t0 + 20 * MINUTE_MS, userChange = true)
        assertEquals(DeliveryState.CANCELLED, log.state(fajr, t0))
        assertTrue(log.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun workerCleanupOfAStaleAlarm_isAUserChange_evenAfterItsTime() {
        // SoundsWorker's self-correcting cleanup removes an alarm left from an earlier state.
        val before = Log().apply { plan(fajr, t0, t0 - DAY_MS); cancel(fajr) }
        assertEquals(DeliveryState.CANCELLED, before.state(fajr, t0))
        assertTrue(before.delays(now = t0 + DAY_MS).isEmpty())

        // The cleanup ran only after the time had passed (the alarm never came): still not missed.
        val after = Log().apply { plan(fajr, t0, t0 - DAY_MS) }
        assertEquals(listOf(t0), after.delays(now = t0 + 30 * MINUTE_MS))
        after.cancel(fajr)
        assertTrue(after.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun rescheduleAfterAToggle_supersedesTheOldTime() {
        // A toggle saves and replans a second later: the old future time is replaced.
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        log.plan(fajr, t0 + 15 * MINUTE_MS, t0 - 60 * MINUTE_MS)
        assertEquals(DeliveryState.SUPERSEDED, log.state(fajr, t0))
        log.fire(fajr, now = t0 + 15 * MINUTE_MS)
        assertTrue(log.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun cancelAll_removesEveryPendingTimeOfThatSourceOnly() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        log.plan(dhuhr, t0 + 6 * 60 * MINUTE_MS, t0 - DAY_MS)
        val event = DeliveryKey.event(7)
        log.plan(event, t0 + 3 * 60 * MINUTE_MS, t0 - DAY_MS)
        log.cancelAll(DeliverySource.SOUND)
        assertEquals(DeliveryState.CANCELLED, log.state(fajr, t0))
        assertEquals(DeliveryState.CANCELLED, log.state(dhuhr, t0 + 6 * 60 * MINUTE_MS))
        assertEquals(DeliveryState.PENDING, log.state(event, t0 + 3 * 60 * MINUTE_MS))
    }

    // ------------------------------------------------------------------ restarts, updates, clock

    @Test
    fun restartOrUpdate_leavesOutTimesFromBefore() {
        val restarted = Log().apply { plan(fajr, t0, t0 - DAY_MS); bootCount = 2 }
        assertTrue(restarted.delays(now = t0 + DAY_MS).isEmpty())
        // A fire after the restart doesn't match a time registered before it.
        restarted.fire(fajr, now = t0 + 10 * MINUTE_MS)
        assertEquals(DeliveryState.PENDING, restarted.state(fajr, t0))

        val updated = Log().apply { plan(fajr, t0, t0 - DAY_MS); appVersion = 2 }
        assertTrue(updated.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun clockChange_supersedesOnlyWhatWasPlannedBefore() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS)
        log.clockChanged(now = t0 - 60 * MINUTE_MS)
        log.plan(dhuhr, t0 + 6 * 60 * MINUTE_MS, t0 - 59 * MINUTE_MS)
        assertEquals(DeliveryState.SUPERSEDED, log.state(fajr, t0))
        assertEquals(DeliveryState.PENDING, log.state(dhuhr, t0 + 6 * 60 * MINUTE_MS))
    }

    @Test
    fun clockSetForward_anAlarmGoingOffBeforeTheHook_isSupersededNeverLate() {
        val log = Log()
        log.plan(fajr, t0, t0 - 10 * MINUTE_MS)
        // At t0 - 9 min the clock jumps 30 min forward: the alarm goes off at once, "21 min late",
        // and only then does the time-change hook run.
        log.setClock(30 * MINUTE_MS)
        log.fire(fajr, now = t0 + 21 * MINUTE_MS)
        assertEquals(DeliveryState.SUPERSEDED, log.state(fajr, t0))
        log.clockChanged(now = t0 + 21 * MINUTE_MS + 1_000)
        assertTrue(log.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun clockSetForward_aTimeThatNeverWentOff_isNotMissed() {
        // The hook never ran (the app was stopped): the comparison with now still leaves it out.
        val log = Log()
        log.plan(fajr, t0, t0 - 10 * MINUTE_MS)
        log.setClock(30 * MINUTE_MS)
        assertEquals(DeliveryState.PENDING, log.state(fajr, t0))
        assertTrue(log.delays(now = t0 + 30 * MINUTE_MS).isEmpty())
        assertTrue(log.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun clockSetBack_isSupersededAndNeverMissed() {
        // Set back an hour at t0 - 5 min: the alarm goes off at its clock time, an hour later.
        val fired = Log()
        fired.plan(fajr, t0, t0 - 10 * MINUTE_MS)
        fired.setClock(-60 * MINUTE_MS)
        fired.fire(fajr, now = t0)
        assertEquals(DeliveryState.SUPERSEDED, fired.state(fajr, t0))
        assertTrue(fired.delays(now = t0 + DAY_MS).isEmpty())

        val missed = Log()
        missed.plan(fajr, t0, t0 - 10 * MINUTE_MS)
        missed.setClock(-60 * MINUTE_MS)
        assertTrue(missed.delays(now = t0 + 30 * MINUTE_MS).isEmpty())
    }

    @Test
    fun noClockChange_lateAndMissedStillCount_evenWithSmallDrift() {
        val late = Log()
        late.plan(fajr, t0, t0 - 10 * MINUTE_MS)
        late.setClock(30_000) // a network time correction, under a minute
        late.fire(fajr, now = t0 + 6 * MINUTE_MS)
        assertEquals(DeliveryState.FIRED, late.state(fajr, t0))
        assertEquals(listOf(t0), late.delays(now = t0 + DAY_MS))

        val missed = Log()
        missed.plan(fajr, t0, t0 - 10 * MINUTE_MS)
        missed.setClock(-30_000)
        assertEquals(listOf(t0), missed.delays(now = t0 + 30 * MINUTE_MS))
    }

    @Test
    fun aTimePlannedAfterTheClockChange_isMeasuredNormally() {
        val log = Log()
        log.setClock(60 * MINUTE_MS)
        log.clockChanged(now = t0 - 30 * MINUTE_MS)
        log.plan(fajr, t0, t0 - 20 * MINUTE_MS)
        log.fire(fajr, now = t0 + 6 * MINUTE_MS)
        assertEquals(listOf(t0), log.delays(now = t0 + DAY_MS))
    }

    @Test
    fun inexact_isNeverCounted() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS, exact = false)
        log.fire(fajr, now = t0 + 30 * MINUTE_MS)
        assertTrue(log.delays(now = t0 + DAY_MS).isEmpty())
    }

    @Test
    fun becomingExact_replacesTheInexactTime() {
        val log = Log()
        log.plan(fajr, t0, t0 - DAY_MS, exact = false)
        log.plan(fajr, t0, t0 - 60 * MINUTE_MS, exact = true)
        log.fire(fajr, now = t0 + 30 * MINUTE_MS)
        assertEquals(listOf(t0), log.delays(now = t0 + DAY_MS))
    }

    // ------------------------------------------------------------------ another alert just before

    @Test
    fun anotherAlertUpToTenMinutesBefore_orAtTheSameTime_leavesItOut() {
        for (gap in listOf(0L, 5 * MINUTE_MS, 10 * MINUTE_MS)) {
            val log = Log()
            log.plan(dhuhr, t0 - gap, t0 - DAY_MS)
            log.plan(fajr, t0, t0 - DAY_MS)
            log.fire(fajr, now = t0 + 30 * MINUTE_MS)
            log.fire(dhuhr, now = t0 - gap)
            assertTrue("gap $gap", log.delays(now = t0 + DAY_MS).isEmpty())
        }
    }

    @Test
    fun anotherAlertMoreThanTenMinutesBefore_orAfter_doesNot() {
        for (other in listOf(t0 - 10 * MINUTE_MS - 1, t0 + MINUTE_MS)) {
            val log = Log()
            log.plan(dhuhr, other, t0 - DAY_MS)
            log.plan(fajr, t0, t0 - DAY_MS)
            log.fire(dhuhr, now = other)
            log.fire(fajr, now = t0 + 30 * MINUTE_MS)
            assertEquals("other at $other", listOf(t0), log.delays(now = t0 + DAY_MS))
        }
    }

    @Test
    fun aCancelledAlertBefore_isNoNeighbour() {
        val log = Log()
        log.plan(dhuhr, t0 - 5 * MINUTE_MS, t0 - DAY_MS)
        log.cancel(dhuhr)
        log.plan(fajr, t0, t0 - DAY_MS)
        log.fire(fajr, now = t0 + 30 * MINUTE_MS)
        assertEquals(listOf(t0), log.delays(now = t0 + DAY_MS))
    }

    @Test
    fun alwaysOnNotification_isANeighbourOnlyOnAndroid11AndOlder_andNeverCountedItself() {
        val log = Log()
        val notification = DeliveryKey.notification("FAJR")
        log.plan(notification, t0, t0 - DAY_MS)
        log.plan(fajr, t0, t0 - DAY_MS)
        log.fire(fajr, now = t0 + 30 * MINUTE_MS)
        // The notification's own alarm never went off in the log: still never counted.
        assertTrue(log.delays(now = t0 + DAY_MS, sdkInt = 30).isEmpty())
        assertEquals(listOf(t0), log.delays(now = t0 + DAY_MS, sdkInt = 31))
    }

    // ------------------------------------------------------------------ battery episode

    @Test
    fun episode_needsTwoDelaysWithinSevenDays() {
        assertNull(BatteryEpisode.update(null, listOf(t0)))
        assertNull(BatteryEpisode.update(null, listOf(t0, t0 + 7 * DAY_MS + 1)))
        assertEquals(
            MeasuredDelays(episodeStart = t0 + 7 * DAY_MS, lastDelayAt = t0 + 7 * DAY_MS),
            BatteryEpisode.update(null, listOf(t0 + 7 * DAY_MS, t0))
        )
    }

    @Test
    fun episode_growsWithEachDelayUntilFourteenQuietDays() {
        val started = BatteryEpisode.update(null, listOf(t0, t0 + DAY_MS))!!
        val grown = BatteryEpisode.update(started, listOf(t0, t0 + DAY_MS, t0 + 10 * DAY_MS))
        assertEquals(MeasuredDelays(t0 + DAY_MS, t0 + 10 * DAY_MS), grown)
        // Unchanged when nothing new happened.
        assertEquals(grown, BatteryEpisode.update(grown, listOf(t0 + DAY_MS, t0 + 10 * DAY_MS)))
    }

    @Test
    fun episode_afterItEnds_aNewOneNeedsANewPair() {
        val ended = MeasuredDelays(episodeStart = t0, lastDelayAt = t0 + DAY_MS)
        val quietUntil = t0 + DAY_MS + StatusRules.BATTERY_CLEAR_MS
        // One delay after the end: not yet a new episode.
        assertEquals(ended, BatteryEpisode.update(ended, listOf(t0, t0 + DAY_MS, quietUntil)))
        // A second within 7 days: a new episode, with a new start (and so a new card key).
        assertEquals(
            MeasuredDelays(quietUntil + 2 * DAY_MS, quietUntil + 2 * DAY_MS),
            BatteryEpisode.update(ended, listOf(t0, quietUntil, quietUntil + 2 * DAY_MS))
        )
    }
}
