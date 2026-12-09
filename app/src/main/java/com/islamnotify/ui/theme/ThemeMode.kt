package com.islamnotify.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.luminance

/**
 * True for the app's dark themes. The in-app theme decides this, never the phone's dark mode:
 * every theme has a fixed scheme (see [IslamNotifyTheme]), and only the dark ones have a dark
 * background.
 */
val ColorScheme.isDark: Boolean
    get() = background.luminance() < 0.5f
