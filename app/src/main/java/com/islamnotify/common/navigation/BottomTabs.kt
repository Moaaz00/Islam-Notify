package com.islamnotify.common.navigation

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.islamnotify.R
import com.islamnotify.common.Screen
import com.islamnotify.main.presentation.MainFont

/**
 * The bottom navigation bar: Home · Alarms · Calendar · Athkar · Qibla.
 *
 * A tab whose feature isn't finished has [readyForRelease] = false: it shows in debug builds only.
 *
 * A new tab = an entry here pointing at its feature's root route + that route registered in
 * NavigationRoot + `readyForRelease = true` once the user approves the release.
 */
enum class BottomTab(
    val route: Any,
    @param:StringRes val label: Int,
    @param:DrawableRes val iconRes: Int,
    val readyForRelease: Boolean
) {
    HOME(Screen.Main, R.string.tab_home, R.drawable.ic_drawer_mosque, readyForRelease = true),
    ALARMS(Screen.Alarms, R.string.tab_alarms, R.drawable.ic_drawer_clock, readyForRelease = true),
    CALENDAR(Screen.Calendar, R.string.tab_calendar, R.drawable.ic_drawer_calendar, readyForRelease = true),
    ATHKAR(Screen.Athkar, R.string.tab_athkar, R.drawable.ic_athkar_tab, readyForRelease = true),
    QIBLA(Screen.Qibla, R.string.qibla_title, R.drawable.ic_qibla, readyForRelease = true);

    @Composable
    fun painter(): Painter = painterResource(iconRes)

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

/** The bar itself. Shown by NavigationRoot only while the tab pager root is on top. */
@Composable
fun AppBottomBar(
    tabs: List<BottomTab>,
    selectedTab: BottomTab,
    onTabSelected: (BottomTab) -> Unit
) {
    val labels = tabs.map { stringResource(it.label) }
    BoxWithConstraints {
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val barInsets = NavigationBarDefaults.windowInsets
        val sideInsets = with(density) {
            (barInsets.getLeft(density, layoutDirection) + barInsets.getRight(density, layoutDirection)).toDp()
        }
        val labelSize = rememberTabLabelSize(
            labels = labels,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MainFont),
            tabWidth = (maxWidth - sideInsets) / tabs.size.coerceAtLeast(1) - TabLabelMargin
        )
        Column {
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
            )
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = tab == selectedTab,
                        onClick = { onTabSelected(tab) },
                        icon = { Icon(painter = tab.painter(), contentDescription = null) },
                        label = {
                            Text(
                                text = labels[index],
                                fontFamily = MainFont,
                                fontSize = labelSize,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            // onBackground, not onSurfaceVariant: 10.6:1 on the bar in light themes
                            // (4.4:1 before), about 11.9:1 in dark ones.
                            unselectedIconColor = MaterialTheme.colorScheme.onBackground,
                            unselectedTextColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                }
            }
        }
    }
}

/** Room kept free beside a label inside its tab, so it never touches the next one. */
private val TabLabelMargin = 8.dp

/** The smallest label, as it looks at 100 % font size: smaller than this, a label is cut with "…". */
private val MinTabLabelSize = 12.dp

/**
 * One size for every tab label: the theme's [style] size, or smaller when a large font size would
 * make a label wider than [tabWidth] (e.g. "Calendar" at 200 % on a 360 dp phone). It shrinks in
 * 0.5 sp steps but never below [MinTabLabelSize]; only then does a label end in "…".
 */
@Composable
private fun rememberTabLabelSize(labels: List<String>, style: TextStyle, tabWidth: Dp): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, tabWidth, density) {
        val maxWidthPx = with(density) { tabWidth.toPx() }
        val minSize = with(density) { MinTabLabelSize.toSp() }.value
        fun allFit(size: Float) = labels.all { label ->
            measurer.measure(label, style.copy(fontSize = size.sp), softWrap = false, maxLines = 1)
                .size.width <= maxWidthPx
        }
        var size = style.fontSize.value
        while (size - 0.5f >= minSize && !allFit(size)) size -= 0.5f
        size.sp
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
