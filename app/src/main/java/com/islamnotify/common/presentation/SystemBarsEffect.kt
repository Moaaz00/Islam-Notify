package com.islamnotify.common.presentation

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * How the status and navigation bars look over the current screen. The app's own theme decides,
 * never the phone's dark mode.
 *
 * @property darkStatusIcons dark status-bar icons (light screen top).
 * @property darkNavigationIcons dark navigation-bar icons (light screen bottom; API 26+ only).
 * @property navigationBarColor drawn behind the navigation bar: transparent, so the screen shows
 *   through, except on API 24–25 under a light bottom, where the icons can only be white and need
 *   a dark scrim to be seen.
 */
data class SystemBarsSpec(
    val darkStatusIcons: Boolean,
    val darkNavigationIcons: Boolean,
    val navigationBarColor: Int
) {
    companion object {
        /** androidx's default dark scrim (`EdgeToEdge.DefaultDarkScrim`). */
        val DARK_SCRIM: Int = 0x801B1B1B.toInt()
        const val TRANSPARENT: Int = 0

        /**
         * @param coloredHeader the screen's top is the theme's coloured header (white icons in
         *   every theme).
         * @param darkTheme one of the app's dark themes.
         * @param lightBottom the surface behind the navigation bar is light.
         */
        fun of(sdkInt: Int, coloredHeader: Boolean, darkTheme: Boolean, lightBottom: Boolean): SystemBarsSpec {
            val canDarkenNavigationIcons = sdkInt >= Build.VERSION_CODES.O
            return SystemBarsSpec(
                darkStatusIcons = !coloredHeader && !darkTheme,
                darkNavigationIcons = lightBottom && canDarkenNavigationIcons,
                navigationBarColor = if (lightBottom && !canDarkenNavigationIcons) DARK_SCRIM else TRANSPARENT
            )
        }
    }
}

/**
 * The only place that styles the system bars of MainActivity. The activity turns edge-to-edge on
 * with [WindowCompat.enableEdgeToEdge], which (unlike androidx.activity's `enableEdgeToEdge`)
 * never re-applies the phone's light or dark mode later. Reading [LocalConfiguration] makes this
 * run again after every configuration change as well as after every theme or screen change.
 */
@Composable
fun SystemBarsEffect(spec: SystemBarsSpec) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    if (view.isInEditMode) return
    key(LocalConfiguration.current) {
        SideEffect {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = spec.darkStatusIcons
            controller.isAppearanceLightNavigationBars = spec.darkNavigationIcons
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.navigationBarColor = spec.navigationBarColor
            }
        }
    }
}
