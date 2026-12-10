package com.islamnotify.warnings.data

import android.util.Log
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.warnings.domain.BatteryEpisode
import com.islamnotify.warnings.domain.DeliveryRules
import com.islamnotify.warnings.domain.MeasuredDelays
import com.islamnotify.warnings.domain.StatusRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns the delivery log into the battery episode for the status checker, and prunes the log.
 * Runs only for the status checker (a screen is open), never in a receiver.
 */
@Singleton
class DeliveryEpisodeReader @Inject constructor(
    database: DeliveryDatabase,
    private val run: DeliveryRun,
    private val episodeStore: BatteryEpisodeStore,
    private val crashReporter: CrashReporter
) {
    private val dao = database.deliveryDao()

    @Volatile
    private var lastPruneAt = 0L

    /** Emits after every write to the log. */
    val changes: Flow<Int> = dao.observeCount()

    /** The current episode (possibly over; StatusRules decides), or null; saves it when it changed. */
    suspend fun episode(sdkInt: Int): MeasuredDelays? = try {
        val now = run.now()
        if (now - lastPruneAt > StatusRules.DAY_MS) {
            dao.deleteBefore(now - KEEP_MS)
            lastPruneAt = now
        }
        val records = dao.since(now - KEEP_MS).map { it.toDomain() }
        val delays = DeliveryRules.countedDelays(records, run.context(now), sdkInt)
        val saved = episodeStore.episode()
        val episode = BatteryEpisode.update(saved, delays)
        if (episode != null && episode != saved) episodeStore.save(episode)
        episode
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // No measured battery card until the next check; everything else keeps working.
        Log.e(TAG, "episode check failed", e)
        crashReporter.recordNonFatal(e)
        null
    }

    private companion object {
        const val TAG = "DeliveryLog"

        /** Longer than the 7-day start window plus the 14 days an episode lasts. */
        const val KEEP_MS = 21 * StatusRules.DAY_MS
    }
}
