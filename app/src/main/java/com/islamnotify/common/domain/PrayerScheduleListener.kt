package com.islamnotify.common.domain

/**
 * Shared hook for features that plan things around prayer times (alarms, athkar reminders, …).
 *
 * Implementations are contributed with `@Binds @IntoSet` in the feature's own Hilt module and are
 * called through [com.islamnotify.common.data.PrayerScheduleNotifier] — never directly — so one
 * failing feature can't stop the others.
 *
 * Called on a background dispatcher. May be called when nothing changed for this feature (e.g. on
 * first run), so implementations must be cheap and idempotent, and must not use the network.
 */
interface PrayerScheduleListener {

    enum class Reason {
        /** Phone finished booting (after unlock) or the app was updated: Android dropped all alarms. */
        BOOT_OR_UPDATE,

        /** The clock or time zone changed. */
        TIME_OR_ZONE_CHANGED,

        /** Saved location, calculation method or minute adjustments changed, so prayer times moved. */
        PRAYER_INPUTS_CHANGED
    }

    suspend fun onPrayerScheduleChanged(reason: Reason)
}
