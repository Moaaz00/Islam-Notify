package com.islamnotify.qibla.data.map

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager

/**
 * Thread-safe, idempotent bootstrapper for the MapLibre Android SDK.
 *
 * Guarantees the following ordering before any `MapView` is constructed:
 * 1. Initializes the singleton via [MapLibre.getInstance] (required before `HttpRequestImpl` class init).
 * 2. Configures MapLibre's OkHttp client with an IslamNotify `User-Agent` via [HttpRequestUtil].
 * 3. Caps the ambient tile cache via [OfflineManager.setMaximumAmbientCacheSize].
 *
 * **Offline compliance:** This initializer never creates offline regions or packs.
 */
object MapLibreInitializer {
    private const val TAG = "MapLibreInitializer"
    private const val MAX_REQUESTS_PER_HOST = 4

    private val lock = Any()

    @Volatile
    private var initialized: Boolean = false

    /** Returns `true` after [ensureInitialized] has completed successfully. */
    fun hasInitialized(): Boolean = initialized

    /**
     * Initializes MapLibre safely using `context.applicationContext`.
     *
     * Safe to call multiple times or from different components; subsequent calls are no-ops.
     * Call this before inflating or constructing any `MapView`.
     *
     * @return `true` when MapLibre core initialization succeeded, `false` if initialization failed.
     */
    fun ensureInitialized(context: Context): Boolean {
        if (initialized) return true
        val appContext = context.applicationContext
        synchronized(lock) {
            if (initialized) return true

            try {
                // 1. Initialize MapLibre singleton first (HttpRequestImpl.<clinit> reads MapLibre context).
                MapLibre.getInstance(appContext)

                // 2. Configure unique User-Agent and OpenFreeMap max-4-parallel-requests cap.
                val userAgent = QiblaMapConfig.buildUserAgent(resolveVersionName(appContext))
                val dispatcher = Dispatcher().apply {
                    maxRequestsPerHost = MAX_REQUESTS_PER_HOST
                }
                val okHttpClient = OkHttpClient.Builder()
                    .dispatcher(dispatcher)
                    .addInterceptor { chain ->
                        val request = chain.request().newBuilder()
                            .header("User-Agent", userAgent)
                            .build()
                        chain.proceed(request)
                    }
                    .build()
                HttpRequestUtil.setOkHttpClient(okHttpClient)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to initialize MapLibre: ${t.javaClass.simpleName}")
                return false
            }

            // 3. Enforce ambient cache cap as best-effort so cache errors never undo core init.
            try {
                OfflineManager.getInstance(appContext).setMaximumAmbientCacheSize(
                    QiblaMapConfig.AMBIENT_CACHE_SIZE_BYTES,
                    object : OfflineManager.FileSourceCallback {
                        override fun onSuccess() {
                            Log.d(
                                TAG,
                                "Ambient cache capped at ${QiblaMapConfig.AMBIENT_CACHE_SIZE_BYTES} bytes",
                            )
                        }

                        override fun onError(message: String) {
                            Log.w(TAG, "Failed to set ambient cache size: $message")
                        }
                    },
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Skipping ambient cache cap: ${t.javaClass.simpleName}")
            }

            initialized = true
            return true
        }
    }

    private fun resolveVersionName(context: Context): String? = try {
        val packageManager = context.packageManager
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(context.packageName, 0)
        }
        packageInfo.versionName
    } catch (_: Throwable) {
        null
    }
}
