package com.islamnotify.alarm.data

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.islamnotify.alarm.domain.AlarmDefaults
import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.AlarmScheduler
import com.islamnotify.common.domain.CrashReporter
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** A delayed check for an interrupted ring or an edit waiting for that ring to end. */
@HiltWorker
class RingRecoveryWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: AlarmRepository,
    private val scheduler: AlarmScheduler,
    private val session: AlarmRingingSession,
    private val reporter: CrashReporter
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getLong(ID, -1L)
        val start = inputData.getLong(START, -1L)
        return try {
            val alarm = repository.get(id) ?: return Result.success()
            val unregisteredEdit = alarm.ringingSince == null && alarm.enabled &&
                alarm.nextRingAt == null && alarm.snoozedUntil == null
            if (alarm.ringingSince != start && !unregisteredEdit) return Result.success()
            // Another ring joining the session extends its time limit.
            if (session.isActive(id)) return Result.retry()
            scheduler.reschedule(id)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reporter.recordNonFatal(e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val ID = "alarmId"
        private const val START = "ringStart"

        fun enqueue(context: Context, id: Long, start: Long) {
            val check = OneTimeWorkRequestBuilder<RingRecoveryWorker>()
                .setInputData(workDataOf(ID to id, START to start))
                .setInitialDelay(AlarmDefaults.RING_MINUTES + 1L, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueue(check)
        }
    }
}
