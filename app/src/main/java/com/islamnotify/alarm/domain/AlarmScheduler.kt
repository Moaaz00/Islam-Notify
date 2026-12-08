package com.islamnotify.alarm.domain

/**
 * Keeps Android's alarm clock in sync with the saved alarms. Only the next ring of each alarm is
 * ever registered; every call recomputes it.
 */
interface AlarmScheduler {
    /** Recomputes and re-registers every alarm (boot, time change, prayer inputs change). */
    suspend fun rescheduleAll()

    /** Recomputes and re-registers one alarm (after it was created, edited, switched or rang). */
    suspend fun reschedule(alarmId: Long)

    /** Unregisters one alarm (before it is deleted). */
    suspend fun cancel(alarmId: Long)

    /** Ends an active snooze early ("Dismiss" on the snoozed notification). */
    suspend fun endSnooze(alarmId: Long)
}
