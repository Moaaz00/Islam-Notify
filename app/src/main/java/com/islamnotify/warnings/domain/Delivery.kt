package com.islamnotify.warnings.domain

import kotlin.math.abs

/** The kinds of alert whose delivery time is logged (Plan 2 §9). */
enum class DeliverySource {
    SOUND,
    EVENT,
    ATHKAR,
    ALARM,

    /**
     * The always-on notification's prayer-time alarms. Never measured themselves; on Android 11
     * and older they share the app's allow-while-idle budget, so they count as "another alert".
     */
    NOTIFICATION
}

/**
 * One alarm slot: one Android alarm that is registered again and again (the same PendingIntent),
 * e.g. Fajr's azan. A new time for the slot replaces its old one.
 */
data class DeliveryKey(val source: DeliverySource, val slot: String) {
    companion object {
        /** [action]: azan, iqama or notify; [prayer]: the PrayerTypes name. */
        fun sound(action: String, prayer: String) = DeliveryKey(DeliverySource.SOUND, "$action:$prayer")
        fun event(requestCode: Int) = DeliveryKey(DeliverySource.EVENT, requestCode.toString())
        fun athkar(kind: String) = DeliveryKey(DeliverySource.ATHKAR, kind)
        fun alarm(id: Long) = DeliveryKey(DeliverySource.ALARM, id.toString())
        fun notification(prayer: String) = DeliveryKey(DeliverySource.NOTIFICATION, prayer)
    }
}

enum class DeliveryState {
    /** Registered and not yet gone off. */
    PENDING,
    FIRED,

    /** Replaced by a newer time for the slot, or made unreliable by a clock or time-zone change. */
    SUPERSEDED,

    /** The user turned it off or changed it (also when that is noticed only as it goes off). */
    CANCELLED
}

/** One planned going-off of a slot. */
data class DeliveryRecord(
    val id: Long,
    val key: DeliveryKey,
    /** When it should go off (epoch millis). */
    val dueAt: Long,
    val plannedAt: Long,
    /** SystemClock.elapsedRealtime() when planned: orders it against a clock change. */
    val plannedElapsed: Long,
    /** Settings.Global.BOOT_COUNT when planned: a restart drops every alarm. */
    val bootCount: Int,
    /** The app's versionCode when planned. */
    val appVersion: Long,
    /** Registered as an exact alarm; inexact ones may legitimately come late. */
    val exact: Boolean,
    val state: DeliveryState,
    val firedAt: Long?
)

/**
 * The phone and app as they are now, to tell which records are still comparable.
 * [elapsed]: SystemClock.elapsedRealtime() at [now].
 */
data class DeliveryContext(val now: Long, val elapsed: Long, val bootCount: Int, val appVersion: Long) {
    fun sameRun(record: DeliveryRecord) = record.bootCount == bootCount && record.appVersion == appVersion

    /**
     * The clock was set since [record] was planned: the wall clock moved against the time since
     * boot by more than [CLOCK_SHIFT_MS], so its due time can't be compared with now. Doesn't
     * depend on the clock-change broadcast arriving first. Only meaningful in the same run.
     */
    fun clockShifted(record: DeliveryRecord): Boolean =
        abs((now - elapsed) - (record.plannedAt - record.plannedElapsed)) > CLOCK_SHIFT_MS

    companion object {
        /** More than normal drift between the wall clock and the time since boot. */
        const val CLOCK_SHIFT_MS = 60_000L
    }
}
