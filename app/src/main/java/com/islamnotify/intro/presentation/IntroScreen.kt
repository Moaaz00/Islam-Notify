package com.islamnotify.intro.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.location.presentation.access.rememberLocationAccessController
import kotlinx.coroutines.launch

/**
 * The intro's pages. Swipe or Next moves on; swipe back or Android's Back goes one page back, and
 * Back on the first page closes the app (the intro shows again next time). Past the location page
 * there is nothing to swipe to until a place is saved, and Next stays off there.
 */
@Composable
fun IntroScreen(
    viewModel: IntroViewModel,
    onChooseCity: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val background = MaterialTheme.colorScheme.background
    if (!state.loaded) {
        Box(
            Modifier
                .fillMaxSize()
                .background(background)
        )
        return
    }
    // Here rather than on the location page, so finding goes on while that page is swiped away.
    val locationController = rememberLocationAccessController()

    val pages = state.pages
    val reachable = IntroRules.reachablePages(pages, placeSaved = state.place != null)
    val pagerState = rememberPagerState(pageCount = { reachable })
    val scope = rememberCoroutineScope()
    val current = pagerState.currentPage
    val page = pages[current]

    fun goTo(index: Int) {
        scope.launch { pagerState.animateScrollToPage(index) }
    }

    BackHandler(enabled = current > 0) { goTo(current - 1) }

    val primary = MaterialTheme.colorScheme.primary
    Scaffold(containerColor = background) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Flattened in landscape and on short pages; every page leaves the same room below its content.
                val wave = IntroRules.waveHeight(maxWidth.value, maxHeight.value).dp
                CompositionLocalProvider(LocalIntroWaveHeight provides wave) {
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
                        when (pages[index]) {
                            IntroPage.WELCOME -> WelcomePage()
                            IntroPage.FEATURES -> FeaturesPage()
                            IntroPage.LOCATION -> LocationPage(
                                state = state,
                                controller = locationController,
                                onUseMyLocation = {
                                    viewModel.onUseMyLocation()
                                    locationController.useMyLocation()
                                },
                                onChooseCity = onChooseCity
                            )
                            IntroPage.NOTIFICATIONS -> NotificationsPage(
                                state = state,
                                preview = viewModel::notificationPreview,
                                onPreviewFailed = viewModel::onNotificationPreviewFailed,
                                onResult = viewModel::onNotificationResult,
                                onCheck = viewModel::onNotificationCheck
                            )
                            IntroPage.READY -> ReadyPage(state)
                        }
                    }
                }

                // Subtle semi-transparent ripple behind the main wave.
                Image(
                    painter = painterResource(R.drawable.ic_wave_background),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(wave * WAVE_BACKGROUND_SHARE)
                        .align(Alignment.BottomCenter)
                )
                // Primary-coloured wave: the wavy edge of the bottom bar.
                Image(
                    painter = painterResource(R.drawable.ic_wave_foreground),
                    contentDescription = null,
                    contentScale = ContentScale.FillBounds,
                    colorFilter = ColorFilter.tint(primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(wave)
                        .align(Alignment.BottomCenter)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(primary)
                    .padding(bottom = innerPadding.calculateBottomPadding())
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PageDots(count = pages.size, current = current)
                Spacer(Modifier.height(24.dp))
                val button = IntroRules.button(page)
                Button(
                    onClick = { if (button == IntroButton.START) viewModel.finish() else goTo(current + 1) },
                    enabled = IntroRules.buttonEnabled(pages, current, reachable),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 20.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = background,
                        contentColor = primary,
                        disabledContainerColor = background.copy(alpha = 0.4f),
                        disabledContentColor = primary.copy(alpha = 0.5f)
                    )
                ) {
                    Text(
                        text = stringResource(
                            when (button) {
                                IntroButton.GET_STARTED -> R.string.intro_get_started
                                IntroButton.START -> R.string.intro_start
                                IntroButton.NEXT -> R.string.intro_next
                            }
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/** The ripple's height next to the main wave's (the drawables are 120 and 140 high). */
private const val WAVE_BACKGROUND_SHARE = 120f / 140f

/** One dot per page of the intro (also the ones not reachable yet); the current one is solid. */
@Composable
private fun PageDots(count: Int, current: Int) {
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val description = stringResource(R.string.intro_page_of, current + 1, count)
    Row(
        // A live region, so TalkBack says the new page after Next or a swipe.
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { index ->
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (index == current) onPrimary else onPrimary.copy(alpha = 0.3f))
            )
        }
    }
}
