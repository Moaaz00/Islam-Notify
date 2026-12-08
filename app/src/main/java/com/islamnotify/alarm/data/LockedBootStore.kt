package com.islamnotify.alarm.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.endOfRing
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Before the first unlock after a restart, the app's normal storage (Room, DataStore) can't be
 * read. This keeps a small copy of every ring currently registered with AlarmManager in
 * device-protected storage, so that:
 * - LockedBootReceiver can register them again after a locked restart;
 * - the ringing service can ring, snooze and stop without Room;
 * - what happened before unlock ([LockedOutcome]) is applied to Room after unlock, so a ring that
 *   did happen isn't reported as missed.
 *
 * Kept in sync by AndroidAlarmScheduler at the single place where registrations change.
 */
@Singleton
class LockedBootStore internal constructor(private val storage: Storage) {

    /** Where the snapshot lives (device-protected prefs in the app, memory in tests). */
    interface Storage {
        fun read(): String?
        fun write(value: String)
    }

    @Inject
    constructor(@ApplicationContext context: Context) : this(DeviceProtectedStorage(context))

    private val lock = Any()

    fun snapshot(): LockedSnapshot = synchronized(lock) { load() }

    fun ring(id: Long): LockedRing? = snapshot().rings.firstOrNull { it.id == id }

    /**
     * The ring of [alarm] registered at [at] (replaces any earlier copy of it). [followingAt] is
     * the regular ring after it, so a repeating alarm ended before unlock can still be set again.
     */
    fun putRing(alarm: PrayerAlarm, at: Long, followingAt: Long? = null, followingPrayerEpochDay: Long? = null) = update { s ->
        s.copy(rings = s.rings.filterNot { it.id == alarm.id } + LockedRing.of(alarm, at, followingAt, followingPrayerEpochDay))
    }

    /** Keeps only the copies of [ids] (drops leftovers of deleted alarms). Returns the dropped ids. */
    fun retainOnly(ids: Set<Long>): List<Long> = synchronized(lock) {
        val s = load()
        val dropped = s.rings.filter { it.id !in ids }.map { it.id }
        if (dropped.isNotEmpty()) save(s.copy(rings = s.rings.filter { it.id in ids }))
        dropped
    }

    fun removeRing(id: Long) = update { s -> s.copy(rings = s.rings.filterNot { it.id == id }) }

    /** Records what happened to a ring before unlock (applied to Room after unlock). */
    fun addOutcome(outcome: LockedOutcome) = update { s -> s.copy(outcomes = s.outcomes + outcome) }

    /** Returns and clears the recorded outcomes. */
    fun drainOutcomes(): List<LockedOutcome> = synchronized(lock) {
        val s = load()
        if (s.outcomes.isNotEmpty()) save(s.copy(outcomes = emptyList()))
        s.outcomes
    }

    /** The recorded outcomes, oldest first (not removed; see [dropOutcomes]). */
    fun outcomes(): List<LockedOutcome> = snapshot().outcomes

    /** Removes the [count] oldest outcomes, once they have been applied. */
    fun dropOutcomes(count: Int) {
        if (count <= 0) return
        update { s -> s.copy(outcomes = s.outcomes.drop(count)) }
    }

    private fun update(transform: (LockedSnapshot) -> LockedSnapshot) = synchronized(lock) {
        save(transform(load()))
    }

    private fun load(): LockedSnapshot = try {
        storage.read()?.let { json.decodeFromString(LockedSnapshot.serializer(), it) } ?: LockedSnapshot()
    } catch (e: Exception) {
        // runCatching: android.util.Log isn't available in plain JVM unit tests.
        runCatching { Log.e(TAG, "unreadable locked-boot copy; starting empty", e) }
        LockedSnapshot()
    }

    private fun save(snapshot: LockedSnapshot) = storage.write(json.encodeToString(LockedSnapshot.serializer(), snapshot))

    /** Device-protected SharedPreferences: readable before the first unlock. */
    private class DeviceProtectedStorage(context: Context) : Storage {
        private val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

        override fun read(): String? = prefs.getString(KEY_SNAPSHOT, null)
        override fun write(value: String) = prefs.edit(commit = true) { putString(KEY_SNAPSHOT, value) }
    }

    private companion object {
        const val TAG = "AlarmFlow"
        const val PREFS_FILE = "alarm_locked_boot"
        const val KEY_SNAPSHOT = "snapshot"
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
data class LockedSnapshot(
    val rings: List<LockedRing> = emptyList(),
    val outcomes: List<LockedOutcome> = emptyList()
)

/** A registered ring and everything needed to ring it without Room. */
@Serializable
data class LockedRing(
    val id: Long,
    /** When it rings (a regular ring or an active snooze), epoch millis. */
    val at: Long,
    val kind: String,
    val prayer: String,
    val offsetMinutes: Int,
    val hour: Int,
    val minute: Int,
    val repeatDays: Int,
    val name: String,
    val sound: String,
    val vibrate: Boolean,
    val gentleStart: Boolean,
    val maxSnoozes: Int,
    val snoozeCount: Int,
    val lastSnoozeMinutes: Int,
    /** The regular ring this belongs to (for matching outcomes after unlock). */
    val regularRingAt: Long?,
    /** The regular ring after [regularRingAt], if known. */
    val followingAt: Long? = null,
    /** Prayer days (epoch day) of [regularRingAt] / [followingAt], for prayer alarms. */
    val regularRingPrayerEpochDay: Long? = null,
    val followingPrayerEpochDay: Long? = null
) {
    /** A [PrayerAlarm] good enough to ring (texts, sound, snooze rules); no prayer times needed. */
    fun toAlarm(): PrayerAlarm = PrayerAlarm(
        id = id,
        kind = AlarmKind.entries.find { it.name == kind } ?: AlarmKind.FIXED,
        prayer = PrayerTypes.entries.find { it.name == prayer } ?: PrayerTypes.FAJR,
        offsetMinutes = offsetMinutes,
        hour = hour,
        minute = minute,
        repeatDays = repeatDays.toDays(),
        name = name,
        nameIsCustom = name.isNotBlank(),
        sound = AlarmSound.decode(sound),
        vibrate = vibrate,
        gentleStart = gentleStart,
        maxSnoozes = maxSnoozes,
        snoozeCount = snoozeCount,
        lastSnoozeMinutes = lastSnoozeMinutes,
        nextRingAt = regularRingAt,
        nextRingPrayerEpochDay = regularRingPrayerEpochDay
    )

    /**
     * After this ring ended before unlock: the copy for the following regular ring, or null
     * (one-time alarm, or the following ring isn't known or already past).
     */
    fun next(now: Long): LockedRing? {
        val following = followingAt ?: return null
        if (repeatDays == 0 || following <= now) return null
        return copy(
            at = following, regularRingAt = following, regularRingPrayerEpochDay = followingPrayerEpochDay,
            followingAt = null, followingPrayerEpochDay = null, snoozeCount = 0
        )
    }

    companion object {
        fun of(alarm: PrayerAlarm, at: Long, followingAt: Long? = null, followingPrayerEpochDay: Long? = null) = LockedRing(
            id = alarm.id,
            at = at,
            kind = alarm.kind.name,
            prayer = alarm.prayer.name,
            offsetMinutes = alarm.offsetMinutes,
            hour = alarm.hour,
            minute = alarm.minute,
            repeatDays = alarm.repeatDays.toBits(),
            name = alarm.name,
            sound = alarm.sound.encode(),
            vibrate = alarm.vibrate,
            gentleStart = alarm.gentleStart,
            maxSnoozes = alarm.maxSnoozes,
            snoozeCount = alarm.snoozeCount,
            lastSnoozeMinutes = alarm.lastSnoozeMinutes,
            regularRingAt = alarm.nextRingAt,
            followingAt = followingAt,
            regularRingPrayerEpochDay = alarm.nextRingPrayerEpochDay,
            followingPrayerEpochDay = followingPrayerEpochDay
        )
    }
}

/** What happened to a ring before unlock. */
@Serializable
data class LockedOutcome(
    val id: Long,
    /** The regular ring it belonged to. */
    val regularRingAt: Long?,
    /** Set when it was snoozed (manually or by the time limit). */
    val snoozedUntil: Long? = null,
    val snoozeCount: Int = 0,
    /** True when it ended for good (stopped or missed). */
    val ended: Boolean = false,
    /** Prayer day (epoch day) of [regularRingAt], for prayer alarms. */
    val regularRingPrayerEpochDay: Long? = null
) {
    /**
     * [alarm] with this outcome applied, or null when it's stale.
     *
     * Normally the outcome must belong to the ring Room has now (same regular ring, and that ring
     * not already over). Anything else is stale — including a row the user just changed after
     * unlocking (a new time, skip, undo), which is saved without a ring before the outcomes run.
     *
     * [afterEndedInSameRun]: the previous outcome of this alarm, applied in this same run, ended
     * its ring. Then an outcome for a LATER ring is the following ring registered from the copy
     * before unlock: the alarm is first moved to that ring, then the outcome applies.
     */
    fun applyTo(alarm: PrayerAlarm, afterEndedInSameRun: Boolean = false): PrayerAlarm? {
        val regular = regularRingAt
        val current = alarm.nextRingAt
        val laterRing = regular != null && (current == null || regular > current)
        val base = if (afterEndedInSameRun && laterRing) {
            alarm.copy(
                nextRingAt = regular,
                nextRingPrayerEpochDay = regularRingPrayerEpochDay ?: alarm.nextRingPrayerEpochDay,
                snoozedUntil = null,
                snoozeCount = 0,
                ringingSince = null
            )
        } else {
            if (regular != null && current != null && regular != current) return null
            if (current == null && alarm.snoozedUntil == null) return null // no ring in progress
            alarm
        }
        return if (ended) {
            base.endOfRing()
        } else {
            base.copy(snoozedUntil = snoozedUntil, snoozeCount = snoozeCount, ringingSince = null)
        }
    }
}
