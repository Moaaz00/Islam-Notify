package com.islamnotify.athkar.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.islamnotify.athkar.presentation.athkarGraph
import com.islamnotify.common.Screen
import com.islamnotify.ui.theme.IslamNotifyTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Debug builds only: opens the athkar tab on its own until it is wired into the bottom bar.
 * adb -s emulator-5554 shell am start -n com.islamnotify/.athkar.debug.AthkarDebugActivity
 */
@AndroidEntryPoint
class AthkarDebugActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IslamNotifyTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = Screen.Athkar) {
                    athkarGraph(navController)
                }
            }
        }
    }
}
