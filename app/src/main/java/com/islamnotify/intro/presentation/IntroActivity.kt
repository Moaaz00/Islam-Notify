package com.islamnotify.intro.presentation

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.islamnotify.common.Screen
import com.islamnotify.common.presentation.SystemBarsEffect
import com.islamnotify.common.presentation.SystemBarsSpec
import com.islamnotify.location.presentation.locationGraph
import com.islamnotify.location.presentation.navigateFromResumed
import com.islamnotify.main.presentation.MainActivity
import com.islamnotify.ui.theme.IslamNotifyTheme
import com.islamnotify.ui.theme.isDark
import dagger.hilt.android.AndroidEntryPoint

/**
 * The intro, shown until its Start button is tapped (MainActivity checks `showIntro`). An
 * AppCompatActivity, so the language chip's change applies at once (AppCompat recreates it).
 */
@AndroidEntryPoint
class IntroActivity : AppCompatActivity() {

    private val viewModel: IntroViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bar icons are styled only by SystemBarsEffect, from the app's theme (see MainActivity).
        WindowCompat.enableEdgeToEdge(window)

        val initialTheme = viewModel.initialTheme()

        setContent {
            IslamNotifyTheme(themeType = initialTheme) {
                val navController = rememberNavController()
                val entry by navController.currentBackStackEntryAsState()
                // The pages end in the coloured bar; the city search ends in its surface. A
                // navigation bar at the side (landscape) is over the plain margin kept free for it.
                val onPages = entry?.destination?.hasRoute<Screen.Intro>() != false
                val colors = MaterialTheme.colorScheme
                val density = LocalDensity.current
                val layoutDirection = LocalLayoutDirection.current
                val navigationBars = WindowInsets.navigationBars
                val sideBar = navigationBars.getLeft(density, layoutDirection) > 0 ||
                    navigationBars.getRight(density, layoutDirection) > 0
                val behindBar = when {
                    sideBar -> colors.background
                    onPages -> colors.primary
                    else -> colors.surface
                }
                SystemBarsEffect(
                    SystemBarsSpec.of(
                        sdkInt = Build.VERSION.SDK_INT,
                        coloredHeader = false,
                        darkTheme = colors.isDark,
                        lightBottom = behindBar.luminance() > 0.5f
                    )
                )

                // Opened by whichever activity is on screen when Start's save ends (it may have
                // been recreated meanwhile).
                val done by viewModel.done.collectAsStateWithLifecycle()
                LaunchedEffect(done) { if (done) openApp() }

                // Nothing under a navigation bar or a cutout at the side (landscape): the pages and
                // the city search keep clear of it on a plain margin.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(colors.background)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                ) {
                    NavHost(navController = navController, startDestination = Screen.Intro) {
                        composable<Screen.Intro> {
                            IntroScreen(
                                viewModel = viewModel,
                                onChooseCity = { navController.navigateFromResumed(Screen.CitySearch) }
                            )
                        }
                        locationGraph(navController)
                    }
                }
            }
        }
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
