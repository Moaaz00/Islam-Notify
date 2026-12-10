package com.islamnotify.warnings.domain

import kotlinx.coroutines.flow.Flow

/**
 * The one source of every warning, for the home screen, Settings and the Alarms tab alike.
 * Updates by itself when a setting changes or time passes; Android's own state (permissions,
 * battery restrictions) is read again on [refresh], which every screen calls when it resumes.
 */
interface StatusMonitor {

    /** The card [surface] shows now (home: problems the user hid are skipped), or null. */
    fun card(surface: StatusSurface): Flow<StatusProblem?>

    /** For the home location chip ("· not updated"). */
    val locationNotUpdating: Flow<StatusProblem.LocationNotUpdating?>

    /** Reads Android's state again (call on ON_RESUME). */
    fun refresh()

    /** "×" on the home card: hides [problem] for its time, or until it goes away or changes. */
    suspend fun dismiss(problem: StatusProblem)
}
