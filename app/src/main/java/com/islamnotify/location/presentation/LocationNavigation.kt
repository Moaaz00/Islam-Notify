package com.islamnotify.location.presentation

import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.islamnotify.common.Screen
import com.islamnotify.location.presentation.search.CitySearchScreen

/** Every location destination. Openers navigate to them; each one goes back to its opener when done. */
fun NavGraphBuilder.locationGraph(navController: NavController) {
    composable<Screen.CitySearch> {
        CitySearchScreen(
            onBack = { navController.leave<Screen.CitySearch>() },
            onCityChosen = { navController.leave<Screen.CitySearch>() }
        )
    }
}

/** Goes back from [T] only while it is on top, so a double tap (or Back racing a save) pops once. */
private inline fun <reified T : Any> NavController.leave() {
    if (currentDestination?.hasRoute<T>() == true) popBackStack()
}
