package com.islamnotify.sounds.domain

/**
 * Decides, from moment to moment, whether a prayer sound may be heard. Pure logic (times are
 * passed in), so it is unit-tested without a device.
 *
 * - Before the sound has started: it waits while something blocks it (a call, a recording,
 *   another app holding the audio focus) and gives up once it would start more than
 *   [lateStartLimitMs] after it was due: a late azan is still useful, a very late one is not.
 * - Once started: an interruption pauses it; it resumes when the interruption ends, unless the
 *   interruption lasted longer than [resumeLimitMs] (resuming half an azan after a long call
 *   would surprise the user).
 */
class PlaybackGate(
    private val requestedAtMs: Long,
    private val lateStartLimitMs: Long = LATE_START_LIMIT_MS,
    private val resumeLimitMs: Long = RESUME_LIMIT_MS
) {
    enum class Decision { PLAY, WAIT, GIVE_UP }

    var hasStarted = false
        private set
    private var interruptedAtMs: Long? = null

    fun decide(blocked: Boolean, nowMs: Long): Decision {
        if (!hasStarted) {
            return when {
                nowMs - requestedAtMs > lateStartLimitMs -> Decision.GIVE_UP
                blocked -> Decision.WAIT
                else -> {
                    hasStarted = true
                    Decision.PLAY
                }
            }
        }
        val since = interruptedAtMs
        if (blocked) {
            if (since == null) {
                interruptedAtMs = nowMs
                return Decision.WAIT
            }
            return if (nowMs - since > resumeLimitMs) Decision.GIVE_UP else Decision.WAIT
        }
        if (since != null && nowMs - since > resumeLimitMs) return Decision.GIVE_UP
        interruptedAtMs = null
        return Decision.PLAY
    }

    companion object {
        const val LATE_START_LIMIT_MS = 5 * 60_000L
        const val RESUME_LIMIT_MS = 2 * 60_000L
    }
}
