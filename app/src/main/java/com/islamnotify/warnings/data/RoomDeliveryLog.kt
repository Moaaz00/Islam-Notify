package com.islamnotify.warnings.data

import android.content.Context
import android.util.Log
import androidx.core.os.UserManagerCompat
import androidx.room.withTransaction
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.warnings.domain.DeliveryKey
import com.islamnotify.warnings.domain.DeliveryLedger
import com.islamnotify.warnings.domain.DeliveryLog
import com.islamnotify.warnings.domain.DeliveryRecord
import com.islamnotify.warnings.domain.DeliverySource
import com.islamnotify.warnings.domain.DeliveryState
import com.islamnotify.warnings.domain.LedgerChange
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [DeliveryLog] in Room. Every call is timed when it is made and written in call order by one
 * background consumer, so a receiver never touches the database itself. Before the first unlock
 * (direct boot) the database can't be opened: writes are skipped, and records from before a
 * restart are left out anyway.
 */
@Singleton
class RoomDeliveryLog @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: DeliveryDatabase,
    private val run: DeliveryRun,
    private val crashReporter: CrashReporter
) : DeliveryLog {

    private val dao = database.deliveryDao()
    private val writes = Channel<Write>(Channel.UNLIMITED)

    private class Write(val block: suspend () -> Unit) {
        val done = CompletableDeferred<Unit>()
    }

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (write in writes) perform(write)
        }
    }

    override fun planned(key: DeliveryKey, dueAt: Long, exact: Boolean) {
        val now = run.now()
        val record = DeliveryRecord(
            id = 0, key = key, dueAt = dueAt, plannedAt = now, plannedElapsed = run.elapsed(),
            bootCount = run.bootCount, appVersion = run.appVersion, exact = exact,
            state = DeliveryState.PENDING, firedAt = null
        )
        enqueue { apply(DeliveryLedger.planned(slot(key), record, now)) }
    }

    override fun cancelled(key: DeliveryKey) {
        enqueue { apply(DeliveryLedger.cancelled(slot(key))) }
    }

    override fun cancelledAll(source: DeliverySource) {
        enqueue { apply(DeliveryLedger.cancelled(dao.pending(source.name).map { it.toDomain() })) }
    }

    override suspend fun fired(key: DeliveryKey, userChange: Boolean) {
        val write = firedWrite(key, userChange)
        withTimeoutOrNull(FIRED_WAIT_MS) { write.done.await() }
    }

    override fun firedInBackground(key: DeliveryKey) {
        firedWrite(key, userChange = false)
    }

    /** The clock or time zone changed just now (see [DeliveryClockListener]). */
    fun clockChanged() {
        val context = run.context()
        val changedElapsed = run.elapsed()
        enqueue {
            apply(DeliveryLedger.clockChanged(dao.pending(null).map { it.toDomain() }, context, changedElapsed))
        }
    }

    private fun firedWrite(key: DeliveryKey, userChange: Boolean): Write {
        val context = run.context()
        return enqueue { apply(DeliveryLedger.fired(slot(key), context, userChange)) }
    }

    private fun enqueue(block: suspend () -> Unit): Write = Write(block).also { writes.trySend(it) }

    private suspend fun perform(write: Write) {
        try {
            if (UserManagerCompat.isUserUnlocked(context)) database.withTransaction { write.block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Only this entry is lost; the alert itself is unaffected.
            Log.e(TAG, "write failed", e)
            crashReporter.recordNonFatal(e)
        } finally {
            write.done.complete(Unit)
        }
    }

    private suspend fun slot(key: DeliveryKey) = dao.slot(key.source.name, key.slot).map { it.toDomain() }

    private suspend fun apply(change: LedgerChange) {
        if (change.isEmpty) return
        change.insert?.let { dao.insert(it.toEntity()) }
        if (change.updates.isNotEmpty()) dao.update(change.updates.map { it.toEntity() })
    }

    private companion object {
        const val TAG = "DeliveryLog"

        /** A receiver waits at most this long for its entry, well inside its goAsync window. */
        const val FIRED_WAIT_MS = 1_500L
    }
}
