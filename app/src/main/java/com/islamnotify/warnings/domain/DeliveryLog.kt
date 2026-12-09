package com.islamnotify.warnings.domain

/**
 * Logs when each alert was due and when it went off, for the battery card (Plan 2 §9). Called
 * from the places that register, remove and receive the app's alarms. Writes go through one
 * ordered queue off the main thread; only [fired] waits, briefly.
 */
interface DeliveryLog {

    /** [key]'s alarm was registered for [dueAt] ([exact]: as an exact alarm). */
    fun planned(key: DeliveryKey, dueAt: Long, exact: Boolean)

    /** [key]'s alarm was removed. */
    fun cancelled(key: DeliveryKey)

    /** Every alarm of [source] was removed. */
    fun cancelledAll(source: DeliverySource)

    /**
     * [key]'s alarm went off now ([userChange]: but was skipped because the user changed it).
     * Returns once written, or after a short timeout: call it inside a receiver's goAsync window.
     */
    suspend fun fired(key: DeliveryKey, userChange: Boolean = false)

    /** Like [fired], without waiting: where a foreground service keeps the process alive. */
    fun firedInBackground(key: DeliveryKey)
}
