package com.islamnotify.common.domain

/** What the app remembers about earlier answers to one runtime permission question. */
enum class PermissionHistory {
    /** Not refused since it was last granted (or never asked). */
    NEVER_REFUSED,

    /** Refused at least once: Android showed its rationale flag for it. */
    REFUSED,

    /** Asked by an older version of the app, which didn't keep the answers. */
    UNKNOWN
}

/** What one permission request ended in. */
enum class PermissionOutcome {
    GRANTED,

    /** "Don't allow": Android will still ask next time. */
    DENIED,

    /** Refused for good: Android answers without showing its dialog; only its settings can allow it. */
    BLOCKED,

    /** The dialog was closed with Back or a tap outside: not an answer. */
    DISMISSED
}

/**
 * Tells a refusal, a block and a dismissal apart. Android reports all three as "not granted"; the
 * difference is its rationale flag (true after one refusal, false again once it stops asking) and
 * what happened before. Pure logic, so it is unit-tested on the JVM.
 *
 * - Granted: history starts over.
 * - Not granted, rationale true: the user refused, and Android will ask again.
 * - Not granted, rationale false, refused before: Android stopped asking (a second refusal on
 *   Android 11+, or "Don't ask again" on Android 10 and older): blocked.
 * - Not granted, rationale false, never refused: a dismissal, which never sets the flag.
 * - Not granted, rationale false, history unknown: an older version asked; the request just made
 *   counts as the attempt, so it is taken as blocked.
 */
object PermissionAskRules {

    data class Answer(val outcome: PermissionOutcome, val history: PermissionHistory)

    /** The meaning of a request's result, read with the rationale flag right after it. */
    fun afterRequest(granted: Boolean, rationale: Boolean, history: PermissionHistory): Answer = when {
        granted -> Answer(PermissionOutcome.GRANTED, PermissionHistory.NEVER_REFUSED)
        rationale -> Answer(PermissionOutcome.DENIED, PermissionHistory.REFUSED)
        history == PermissionHistory.NEVER_REFUSED -> Answer(PermissionOutcome.DISMISSED, history)
        else -> Answer(PermissionOutcome.BLOCKED, PermissionHistory.REFUSED)
    }

    /** True when a request would be refused without a dialog: send the user to Android's settings. */
    fun isBlocked(granted: Boolean, rationale: Boolean, history: PermissionHistory): Boolean =
        !granted && !rationale && history == PermissionHistory.REFUSED

    /** The history after looking at the permission outside a request (screen opened or resumed). */
    fun afterCheck(granted: Boolean, rationale: Boolean, history: PermissionHistory): PermissionHistory = when {
        granted -> PermissionHistory.NEVER_REFUSED
        rationale -> PermissionHistory.REFUSED
        else -> history
    }
}
