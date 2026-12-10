package com.islamnotify.warnings.domain

/** What one log event changes: a record to add, and records to update. */
data class LedgerChange(val insert: DeliveryRecord? = null, val updates: List<DeliveryRecord> = emptyList()) {
    val isEmpty get() = insert == null && updates.isEmpty()
}

/**
 * How each event changes a slot's records. Pure: the log loads the slot's records, applies the
 * change, and writes it back.
 */
object DeliveryLedger {

    /** A slot that goes off up to this much before its time still counts as that time. */
    const val EARLY_MS = 60_000L

    /**
     * The slot was registered for [planned]'s time. The same time again changes nothing (workers
     * re-register often). Otherwise its future pending records are superseded and [planned] is
     * added; an overdue pending record stays, so a time that never went off counts as missed.
     */
    fun planned(slotRecords: List<DeliveryRecord>, planned: DeliveryRecord, now: Long): LedgerChange {
        val pending = slotRecords.filter { it.state == DeliveryState.PENDING }
        if (pending.any { it.dueAt == planned.dueAt && it.exact == planned.exact && it.bootCount == planned.bootCount }) {
            return LedgerChange()
        }
        return LedgerChange(
            insert = planned,
            updates = pending.filter { it.dueAt > now }.map { it.copy(state = DeliveryState.SUPERSEDED) }
        )
    }

    /**
     * The slot's alarm was removed (switched off, its sound changed). Every pending record goes,
     * overdue ones too: once removed it can't go off, and the user's change explains why.
     */
    fun cancelled(slotRecords: List<DeliveryRecord>): LedgerChange = LedgerChange(
        updates = slotRecords.filter { it.state == DeliveryState.PENDING }.map { it.copy(state = DeliveryState.CANCELLED) }
    )

    /**
     * The slot's alarm went off at [context]'s now: it belongs to the latest pending time already
     * due (registered in this run of the phone and app). [userChange]: it went off but was skipped
     * because the user changed it meanwhile, which says nothing about delivery. The clock was set
     * since it was planned: superseded, as its lateness can't be measured (the alarm can go off
     * before the clock-change hook has run).
     */
    fun fired(slotRecords: List<DeliveryRecord>, context: DeliveryContext, userChange: Boolean): LedgerChange {
        val record = slotRecords
            .filter { it.state == DeliveryState.PENDING && context.sameRun(it) && it.dueAt <= context.now + EARLY_MS }
            .maxByOrNull { it.dueAt }
            ?: return LedgerChange()
        val updated = when {
            userChange -> record.copy(state = DeliveryState.CANCELLED)
            context.clockShifted(record) -> record.copy(state = DeliveryState.SUPERSEDED)
            else -> record.copy(state = DeliveryState.FIRED, firedAt = context.now)
        }
        return LedgerChange(updates = listOf(updated))
    }

    /**
     * The clock or time zone changed just before [context]'s elapsed time: times registered before
     * can't be compared with when they go off, so they are left out.
     */
    fun clockChanged(pending: List<DeliveryRecord>, context: DeliveryContext): LedgerChange =
        LedgerChange(
            updates = pending
                .filter { it.state == DeliveryState.PENDING && (!context.sameRun(it) || it.plannedElapsed <= context.elapsed) }
                .map { it.copy(state = DeliveryState.SUPERSEDED) }
        )
}
