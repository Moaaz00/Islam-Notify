package com.islamnotify.qibla.data.map

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager

/**
 * Thread-safe, idempotent bootstrapper for the MapLibre Android SDK.
 *
 * Guarantees the following ordering before any `MapView` is constructed:
 * 1. Configures MapLibre's OkHttp client with an IslamNotify `User-Agent` via [HttpRequestUtil].
 * 2. Initializes the singleton via [MapLibre.getInstance].
 * 3. Caps the ambient tile cache via [OfflineManager.setMaximumAmbientCacheSize].
 *
 * **Offline compliance:** This initializer never creates offline regions or packs, and Esri
 * World Imagery tiles ([QiblaMapConfig.ESRI_WORLD_IMAGERY_TILE_URL]) must never be added to any
 * offline pack.
 */
object MapLibreInitializer {
    private const val TAG = "MapLibreInitializer"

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
     */
    fun ensureInitialized(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        synchronized(lock) {
            if (initialized) return

            // 1. Configure unique User-Agent for tile/style requests before network calls start.
            val userAgent = QiblaMapConfig.buildUserAgent(resolveVersionName(appContext))
            val okHttpClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request().newBuilder()
                        .header("User-Agent", userAgent)
                        .build()
                    chain.proceed(request)
                }
                .build()
            HttpRequestUtil.setOkHttpClient(okHttpClient)

            // 2. Initialize MapLibre singleton.
            MapLibre.getInstance(appContext)

            // 3. Enforce ambient cache cap before creating any MapView.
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

            initialized = true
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
