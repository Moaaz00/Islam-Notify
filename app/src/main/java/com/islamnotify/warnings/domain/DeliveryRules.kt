package com.islamnotify.warnings.domain

/**
 * Which logged alerts count as delayed by the phone (Plan 2 §9). Only clear cases count, so the
 * battery card never blames the phone for something else.
 */
object DeliveryRules {

    const val MINUTE_MS = 60_000L

    /** Delayed: went off this late, or not at all this long after its time. */
    const val LATE_MS = 5 * MINUTE_MS

    /** Another alert due this long before (or at the same time) may hold this one back. */
    const val NEIGHBOUR_MS = 10 * MINUTE_MS

    /**
     * The due times of the counted delays. Left out:
     * - not exact (Android may move inexact alarms);
     * - cancelled or superseded (a user change, a clock or time-zone change);
     * - registered before the last restart or app update, if it hadn't gone off by then;
     * - never went off, but the clock was set since it was planned (its time can't be compared);
     * - another alert was due 0–10 minutes before it, or at the same time (Android spaces them).
     *   The always-on notification's alarms count as another alert only on Android 11 and older.
     */
    fun countedDelays(records: List<DeliveryRecord>, context: DeliveryContext, sdkInt: Int): List<Long> {
        val neighbours = records.filter { it.isLive() && (it.key.source != DeliverySource.NOTIFICATION || sdkInt <= 30) }
        return records
            .filter { record ->
                record.key.source != DeliverySource.NOTIFICATION &&
                    record.exact &&
                    isDelayed(record, context) &&
                    neighbours.none { it.id != record.id && it.dueAt in (record.dueAt - NEIGHBOUR_MS)..record.dueAt }
            }
            .map { it.dueAt }
            .sorted()
    }

    private fun isDelayed(record: DeliveryRecord, context: DeliveryContext): Boolean = when (record.state) {
        DeliveryState.FIRED -> record.firedAt != null && record.firedAt - record.dueAt >= LATE_MS
        // Never went off, in the same run of the phone and app (a restart or update drops alarms)
        // and with the clock unchanged since it was planned.
        DeliveryState.PENDING -> context.sameRun(record) && !context.clockShifted(record) &&
            context.now - record.dueAt >= LATE_MS
        DeliveryState.SUPERSEDED, DeliveryState.CANCELLED -> false
    }

    private fun DeliveryRecord.isLive() = state == DeliveryState.PENDING || state == DeliveryState.FIRED
}

/**
 * The battery episode behind the "Some alerts didn't go off on time" card: two counted delays
 * within 7 days start it; it lasts until 14 days after its last delay.
 */
object BatteryEpisode {

    const val START_WINDOW_MS = 7 * StatusRules.DAY_MS

    /**
     * The episode after [delays] (due times of counted delays, any order), continuing [previous]
     * (the saved one, possibly over). Delays up to [previous]'s last one are already in it, so an
     * old pair can't start a new episode. Returns [previous] unchanged when nothing new happened.
     */
    fun update(previous: MeasuredDelays?, delays: List<Long>): MeasuredDelays? {
        var episode = previous
        var candidate: Long? = null
        for (delay in delays.sorted()) {
            val current = episode
            when {
                current != null && delay <= current.lastDelayAt -> Unit
                current != null && delay < current.lastDelayAt + StatusRules.BATTERY_CLEAR_MS ->
                    episode = current.copy(lastDelayAt = delay)
                else -> {
                    val first = candidate
                    if (first != null && delay - first <= START_WINDOW_MS) {
                        episode = MeasuredDelays(episodeStart = delay, lastDelayAt = delay)
                        candidate = null
                    } else {
                        candidate = delay
                    }
                }
            }
        }
        return episode
    }
}
