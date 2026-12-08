package com.islamnotify.alarm.domain

/**
 * Keeps Android's alarm clock in sync with the saved alarms. Only the next ring of each alarm is
 * ever registered; every call recomputes it. All calls are idempotent.
 */
interface AlarmScheduler {
    /**
     * Recomputes and re-registers every alarm (boot, time change, prayer inputs change, app start).
     * @param afterBoot right after boot nothing can be "in flight", so overdue rings count as missed.
     */
    suspend fun rescheduleAll(afterBoot: Boolean = false)

    /** Runs [rescheduleAll] once for this process, on a background scope (from Application). */
    fun rescheduleAllOnStart()

    /** Recomputes and re-registers one alarm (after it was created, edited, switched or rang). */
    suspend fun reschedule(alarmId: Long)

    /** Unregisters one alarm (before it is deleted). */
    suspend fun cancel(alarmId: Long)

    /** Ends an active snooze early ("Dismiss" on the snoozed notification). */
    suspend fun endSnooze(alarmId: Long)

    /** The ring could not start (service not allowed, notifications blocked): report it, move on. */
    suspend fun reportRingFailed(alarmId: Long)
}
