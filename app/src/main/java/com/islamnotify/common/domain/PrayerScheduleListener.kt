package com.islamnotify.common.domain

/**
 * Shared hook for features that plan things around prayer times (alarms, athkar reminders, …).
 * Fired on boot, clock/zone changes, prayer-input changes and once per app start (see [Reason]),
 * so a feature can keep all of its (re)registration in one place.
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
        PRAYER_INPUTS_CHANGED,

        /**
         * Android 12/12L: the user allowed exact alarms. What was planned while they were off was
         * registered inexactly (it may fire minutes late), so register it again.
         */
        EXACT_ALARMS_ALLOWED,

        /**
         * The app's process started (any start: launcher, a notification, a broadcast, after a
         * force stop). Fired once per process, and only when the user has unlocked the phone since
         * it booted. Repairs registrations the system dropped (e.g. a force stop clears all
         * alarms). Nothing changed in most cases, so handling it must be cheap and must not move
         * anything that is already correctly planned (a ringing or snoozed alarm, a pending reminder).
         */
        APP_START
    }

    suspend fun onPrayerScheduleChanged(reason: Reason)
}
