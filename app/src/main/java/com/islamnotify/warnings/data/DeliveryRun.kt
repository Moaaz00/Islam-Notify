package com.islamnotify.warnings.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import com.islamnotify.warnings.domain.DeliveryContext
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** This run of the phone (boot count) and of the app (version). Neither changes within a process. */
@Singleton
class DeliveryRun @Inject constructor(@param:ApplicationContext private val context: Context) {

    val bootCount: Int by lazy { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0) }

    val appVersion: Long by lazy {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        PackageInfoCompat.getLongVersionCode(info)
    }

    fun now() = System.currentTimeMillis()

    fun elapsed() = SystemClock.elapsedRealtime()

    fun context(now: Long = now()) = DeliveryContext(now, elapsed(), bootCount, appVersion)
}
