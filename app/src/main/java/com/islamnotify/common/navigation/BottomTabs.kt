package com.islamnotify.common.navigation

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.annotation.DrawableRes
import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.islamnotify.R
import com.islamnotify.common.Screen
import com.islamnotify.main.presentation.MainFont
import kotlinx.serialization.Serializable

/**
 * The bottom navigation bar: Home · Alarms · Calendar · Athkar.
 *
 * A tab whose feature isn't finished has [readyForRelease] = false: it shows in debug builds only.
 *
 * How a feature plugs its tab in (Calendar shown; Athkar is the same with Screen.Athkar):
 *  1. here: `CALENDAR(Screen.Calendar, …, readyForRelease = true)`;
 *  2. here: delete the calendar line in [placeholderTabs], [CalendarPlaceholderRoute] and
 *     [CalendarTabPlaceholder];
 *  3. in NavigationRoot: register its own `composable<Screen.Calendar> { CalendarRoute(onBack = null) }`.
 */
enum class BottomTab(
    val route: Any,
    @param:StringRes val label: Int,
    @param:DrawableRes val iconRes: Int?,
    val readyForRelease: Boolean
) {
    HOME(Screen.Main, R.string.tab_home, R.drawable.ic_drawer_mosque, readyForRelease = true),
    ALARMS(Screen.Alarms, R.string.tab_alarms, R.drawable.ic_drawer_clock, readyForRelease = true),
    CALENDAR(CalendarPlaceholderRoute, R.string.tab_calendar, R.drawable.ic_drawer_calendar, readyForRelease = false),
    // The app has no athkar icon yet; the Athkar feature brings its own drawable.
    ATHKAR(AthkarPlaceholderRoute, R.string.tab_athkar, iconRes = null, readyForRelease = false);

    @Composable
    fun painter(): Painter =
        iconRes?.let { painterResource(it) } ?: rememberVectorPainter(Icons.Filled.Favorite)

    companion object {
        /** Tabs shown in this build: unfinished ones only in debuggable builds. */
        fun visible(context: Context): List<BottomTab> {
            val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            return entries.filter { it.readyForRelease || debuggable }
        }

        /** The tab whose root is [route], or null. */
        fun forRoute(route: Any): BottomTab? = entries.firstOrNull { it.route == route }
    }
}

/** Temporary tab roots until the Calendar / Athkar features plug in their own routes. */
@Keep @Serializable data object CalendarPlaceholderRoute
@Keep @Serializable data object AthkarPlaceholderRoute

/** Registers the placeholder tab screens. Called once from NavigationRoot's NavHost. */
fun NavGraphBuilder.placeholderTabs() {
    composable<CalendarPlaceholderRoute> { CalendarTabPlaceholder() }
    composable<AthkarPlaceholderRoute> { AthkarTabPlaceholder() }
}

@Composable
fun CalendarTabPlaceholder() = ComingSoonScreen(BottomTab.CALENDAR)

@Composable
fun AthkarTabPlaceholder() = ComingSoonScreen(BottomTab.ATHKAR)

@Composable
private fun ComingSoonScreen(tab: BottomTab) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            painter = tab.painter(),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(44.dp)
        )
        Text(
            text = stringResource(tab.label),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = MainFont,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            text = stringResource(R.string.tab_coming_soon),
            fontFamily = MainFont,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** The bar itself. Shown by NavigationRoot only while a tab's root screen is on top. */
@Composable
fun AppBottomBar(
    tabs: List<BottomTab>,
    currentDestination: NavDestination?,
    onTabSelected: (BottomTab) -> Unit
) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        tabs.forEach { tab ->
            NavigationBarItem(
                selected = currentDestination.isOnTab(tab),
                onClick = { onTabSelected(tab) },
                icon = { Icon(painter = tab.painter(), contentDescription = null) },
                label = { Text(stringResource(tab.label), fontFamily = MainFont) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

fun NavDestination?.isOnTab(tab: BottomTab): Boolean =
    this?.hierarchy?.any { it.hasRoute(tab.route::class) } == true

/** True when [this] destination is the root screen of one of [tabs] (the bar is shown there). */
fun NavDestination?.isTabRoot(tabs: List<BottomTab>): Boolean =
    this != null && tabs.any { hasRoute(it.route::class) }

/**
 * For deep links (notification taps): opens [tab] and drops — without saving — whatever was on
 * screen (e.g. Settings with a dialog), so a later tap on Home shows Home, not that old stack.
 */
fun NavController.openTabFromLink(tab: BottomTab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = false }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Standard bottom-bar navigation: one copy of each tab, each tab keeps its state, Back from any
 * tab returns to Home.
 */
fun NavController.navigateToTab(tab: BottomTab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
