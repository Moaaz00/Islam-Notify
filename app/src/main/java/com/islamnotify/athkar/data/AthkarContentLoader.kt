package com.islamnotify.athkar.data

import android.content.Context
import android.util.Log
import com.islamnotify.athkar.domain.model.AthkarContent
import com.islamnotify.common.domain.CrashReporter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Loads the shipped athkar once per process. */
@Singleton
class AthkarContentLoader @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val crashReporter: CrashReporter
) {
    private val mutex = Mutex()
    @Volatile private var cached: AthkarContent? = null

    suspend fun get(): AthkarContent = cached ?: mutex.withLock {
        cached ?: load().also { cached = it }
    }

    private suspend fun load(): AthkarContent = withContext(Dispatchers.IO) {
        try {
            val json = context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val result = AthkarContentParser.parse(json)
            if (result.problems.isNotEmpty()) {
                Log.w(TAG, "content problems: ${result.problems}")
                crashReporter.log("Athkar content: ${result.problems.size} entries dropped: ${result.problems.take(5)}")
            }
            result.content
        } catch (e: Exception) {
            // A broken asset is a build defect; keep the screen usable (empty) and report it.
            Log.e(TAG, "failed to load $ASSET", e)
            crashReporter.recordNonFatal(e)
            AthkarContent(emptyMap(), emptyList())
        }
    }

    private companion object {
        const val ASSET = "athkar/athkar.json"
        const val TAG = "Athkar"
    }
}
