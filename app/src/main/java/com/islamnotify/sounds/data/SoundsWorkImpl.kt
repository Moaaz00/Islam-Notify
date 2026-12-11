package com.islamnotify.sounds.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Context.VIBRATOR_MANAGER_SERVICE
import android.content.Context.VIBRATOR_SERVICE
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.islamnotify.android.AlarmReceiver
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.domain.SoundStateCycle
import com.islamnotify.sounds.domain.SoundStates
import com.islamnotify.sounds.domain.SoundsConfig
import com.islamnotify.sounds.domain.SoundsWork
import com.islamnotify.sounds.utils.SoundsUtils
import com.islamnotify.warnings.domain.AlertFeatures
import com.islamnotify.warnings.domain.DeliveryLog
import com.islamnotify.warnings.domain.DeliverySource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class SoundsWorkImpl @Inject constructor(
    @param:ApplicationContext val context: Context,
    val alarmManager: AlarmManager,
    val soundsDataStore: SoundsDataStore,
    val crashReporter: CrashReporter,
    val deliveryLog: DeliveryLog
) : SoundsWork {

    companion object {
        const val WORK_REQUEST_TAG = "SOUNDS_ONE_TIME_WORK_REQUEST_TAG"
        const val TAG = "SoundsFlow"
        const val RESCHEDULE_WORK_NAME = "SOUNDS_RESCHEDULE_AFTER_CHANGE"
        const val PRAYER_TIMING_WORK_NAME = "SOUNDS_RESCHEDULE_AFTER_TIMING_CHANGE"
        const val RESCHEDULE_DELAY_MS = 1_000L
    }

    override fun startScheduling() {
        val oneTimeWorkRequest = OneTimeWorkRequestBuilder<SoundsWorker>().build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_REQUEST_TAG,
            ExistingWorkPolicy.REPLACE,
            oneTimeWorkRequest
        )

        Log.d(TAG, "startWork: worker is requested")
    }

    override suspend fun onPrayerTimesChanged() {
        if (AlertFeatures.prayerSoundsOn(getSoundsConfig().first())) {
            rescheduleAfterChange(prayerTimesChanged = true)
        }
    }

    override fun cancel() {
        try {
            val workManager = WorkManager.getInstance(context)

            // 1. Cancel all WorkManager workers (Primary and Midnight Fallback)
            workManager.cancelUniqueWork(WORK_REQUEST_TAG)
            workManager.cancelUniqueWork(SoundsUtils.MIDNIGHT_WORK_REQUEST_TAG)
            workManager.cancelUniqueWork(RESCHEDULE_WORK_NAME)
            workManager.cancelUniqueWork(PRAYER_TIMING_WORK_NAME)
            Log.d(TAG, "cancel: WorkManager tasks cancelled")

            // 2. Cancel Midnight AlarmManager Request
            val midnightIntent = Intent(context, AlarmReceiver::class.java).apply {
                action = SoundsUtils.ACTION_SOUNDS_MIDNIGHT_REQUEST
            }
            val midnightPendingIntent = PendingIntent.getBroadcast(
                context,
                SoundsUtils.REQUEST_CODE_SOUNDS_MIDNIGHT_REQUEST,
                midnightIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            midnightPendingIntent?.let {
                alarmManager.cancel(it)
                it.cancel()
            }

            // 3. Cancel all Prayer Sound Alarms
            val prayerActions = listOf(
                SoundsUtils.ACTION_AZAN_SOUND,
                SoundsUtils.ACTION_IQAMA_SOUND,
                SoundsUtils.ACTION_NOTIFY_SOUND
            )

            PrayerTypes.entries.forEach { prayerType ->
                prayerActions.forEach { actionName ->
                    val intent = Intent(context, AlarmReceiver::class.java).apply {
                        action = actionName
                    }

                    val pendingIntent = PendingIntent.getBroadcast(
                        context,
                        prayerType.name.hashCode(),
                        intent,
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                    )

                    pendingIntent?.let {
                        alarmManager.cancel(it)
                        it.cancel()
                    }
                }
            }

            deliveryLog.cancelledAll(DeliverySource.SOUND)
            Log.d(TAG, "cancel: All alarms and workers have been cleared")
        } catch (e: Exception) {
            Log.e(TAG, "cancel: Error while cancelling sounds", e)
            crashReporter.recordNonFatal(e)
        }
    }

    override fun getSoundsConfig(): Flow<SoundsConfig> {
        return soundsDataStore.getConfig()
    }

    override suspend fun saveConfig(transform: (SoundsConfig) -> SoundsConfig) {
        val  config: SoundsConfig = getSoundsConfig().first()
        val updatedConfig = transform(config)
        soundsDataStore.saveConfig(updatedConfig)
    }

    override suspend fun toggleSoundState(prayerType: PrayerTypes): SoundStates? =
        // A tap is the user's intent: finish saving it and queueing the rebuild even if the
        // caller's scope (the screen's ViewModel) is cleared meanwhile.
        withContext(NonCancellable) {
            if (!SoundStateCycle.hasButton(prayerType)) return@withContext null
            // Queued before saving: the rebuild runs a second later and reads whatever is saved
            // then, so a process death between the two steps can't leave a saved change unplanned.
            rescheduleAfterChange()
            soundsDataStore.toggleSoundState(prayerType)
        }

    /**
     * Rebuilds the sound alarms once the user stops changing them: each call replaces the
     * pending request, so only the last one runs, [RESCHEDULE_DELAY_MS] after it. WorkManager
     * persists the request, so it also runs if the app is closed or its process dies first.
     * No cancel-all is needed: [SoundsWorker] removes the alarms that no longer match the saved
     * states. Its own unique name, so the undelayed [startScheduling] can't replace it.
     */
    private suspend fun rescheduleAfterChange(prayerTimesChanged: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<SoundsWorker>()
            .setInputData(workDataOf(SoundsWorker.PRAYER_TIMES_CHANGED to prayerTimesChanged))
            .setInitialDelay(RESCHEDULE_DELAY_MS, TimeUnit.MILLISECONDS)
            .build()
        try {
            // A sound-button tap must not replace a timing rebuild that needs to remove old triggers.
            val workName = if (prayerTimesChanged) PRAYER_TIMING_WORK_NAME else RESCHEDULE_WORK_NAME
            WorkManager.getInstance(context)
                .enqueueUniqueWork(workName, ExistingWorkPolicy.REPLACE, request)
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The change is still saved: the next app start (MainViewModel) or the midnight run
            // plans it, and AlarmReceiver skips any alarm that no longer matches it.
            Log.e(TAG, "rescheduleAfterChange: enqueue failed", e)
            crashReporter.recordNonFatal(e)
        }
    }

}