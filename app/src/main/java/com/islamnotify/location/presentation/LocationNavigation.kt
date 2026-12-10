package com.islamnotify.location.presentation

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.islamnotify.common.Screen
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.presentation.search.CitySearchScreen
import com.islamnotify.location.presentation.settings.LocationSettingsScreen

/** Every location destination. Openers navigate to them; each one goes back to its opener when done. */
fun NavGraphBuilder.locationGraph(navController: NavController) {
    composable<Screen.CitySearch> {
        CitySearchScreen(
            onBack = { navController.leave<Screen.CitySearch>() },
            onCityChosen = { navController.leave<Screen.CitySearch>() }
        )
    }
    composable<Screen.PlacePreview> {
        CitySearchScreen(
            onBack = { navController.leave<Screen.PlacePreview>() },
            onCityChosen = { navController.leave<Screen.PlacePreview>() }
        )
    }
    composable<Screen.LocationSettings> {
        LocationSettingsScreen(
            onBack = { navController.leave<Screen.LocationSettings>() },
            onChooseCity = { navController.navigateFromResumed(Screen.CitySearch) },
            onRecentPlace = { navController.navigateFromResumed(placePreview(it)) }
        )
    }
}

/** The route that previews [place] before "Use this city". */
fun placePreview(place: NamedPlace): Screen.PlacePreview = Screen.PlacePreview(
    name = place.name,
    countryCode = place.countryCode,
    latitude = place.latitude,
    longitude = place.longitude,
    languageTag = place.languageTag
)

internal fun Screen.PlacePreview.toNamedPlace(): NamedPlace = NamedPlace(
    name = name,
    countryCode = countryCode,
    latitude = latitude,
    longitude = longitude,
    languageTag = languageTag
)

/**
 * Opens [route] only from a screen that is fully shown: a double tap (or a tap during the
 * transition) must not push the same screen twice.
 */
fun NavController.navigateFromResumed(route: Any) {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) navigate(route)
}

/** Goes back from [T] only while it is on top, so a double tap (or Back racing a save) pops once. */
private inline fun <reified T : Any> NavController.leave() {
    if (currentDestination?.hasRoute<T>() == true) popBackStack()
}
