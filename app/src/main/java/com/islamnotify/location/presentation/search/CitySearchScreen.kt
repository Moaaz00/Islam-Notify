package com.islamnotify.location.presentation.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.alarm.presentation.AlarmText
import com.islamnotify.location.domain.model.CityCandidate
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.presentation.areaLabel
import com.islamnotify.location.presentation.placeLabel
import com.islamnotify.settings.presentation.toDisplayString

/**
 * Choose a city: search, check today's times, then "Use this city". [onCityChosen] runs once the
 * city is saved; the opener just closes the screen (the saved location is observed everywhere).
 */
@Composable
fun CitySearchScreen(
    onBack: () -> Unit,
    onCityChosen: () -> Unit,
    viewModel: CitySearchViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The keyboard opens with the screen only: not again after "Search again" or a rotation.
    var focusedOnce by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.chosen) {
        if (state.chosen) onCityChosen()
    }
    // Back from the preview returns to the results; from the search it closes the screen. Opened
    // for one place, the preview is the screen's start, so Back closes it.
    val previewIsStart = state.openedForPlace
    BackHandler(enabled = state.selection != null && !previewIsStart) { viewModel.searchAgain() }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        TopBar(onBack = { if (state.selection != null && !previewIsStart) viewModel.searchAgain() else onBack() })

        val selection = state.selection
        if (selection != null) {
            CityPreviewPanel(
                selection = selection,
                onUse = viewModel::useCity,
                onSearchAgain = viewModel::searchAgain
            )
        } else {
            SearchPanel(
                state = state,
                requestFocus = !focusedOnce,
                onFocusRequested = { focusedOnce = true },
                onQueryChange = viewModel::onQueryChange,
                onRetry = viewModel::retry,
                onCity = viewModel::select,
                onRecent = viewModel::select
            )
        }
    }
}

@Composable
private fun TopBar(onBack: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painter = painterResource(R.drawable.ic_back_arrow),
                contentDescription = stringResource(R.string.city_search_back),
                tint = MaterialTheme.colorScheme.onBackground,
                // The app's arrow isn't autoMirrored.
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { scaleX = if (rtl) -1f else 1f }
            )
        }
        Text(
            text = stringResource(R.string.city_search_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() }
        )
    }
}

// ------------------------------------------------------------------------------------- search

@Composable
private fun SearchPanel(
    state: CitySearchUiState,
    requestFocus: Boolean,
    onFocusRequested: () -> Unit,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onCity: (CityCandidate) -> Unit,
    onRecent: (NamedPlace) -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(state.supported) {
        if (state.supported && requestFocus) {
            focusRequester.requestFocus()
            onFocusRequested()
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (state.supported) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .focusRequester(focusRequester),
                label = { Text(stringResource(R.string.city_search_field)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.city_search_clear))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
            )
        }

        when (val status = state.status) {
            CitySearchStatus.Idle -> IdleContent(state, onRecent)
            CitySearchStatus.Searching -> Searching()
            is CitySearchStatus.Results -> CityList(
                cities = status.cities,
                onCity = { focusManager.clearFocus(); onCity(it) }
            )
            CitySearchStatus.NoResults -> Message(stringResource(R.string.city_search_no_results))
            CitySearchStatus.Offline -> Problem(stringResource(R.string.city_search_offline), onRetry)
            CitySearchStatus.Failed -> Problem(stringResource(R.string.city_search_failed), onRetry)
            // Also shown with supported = false, so IdleContent says search isn't available.
            CitySearchStatus.NotSupported -> IdleContent(state, onRecent)
        }
    }
}

/** Nothing searched yet: what to type (or that search can't work here), then the recent places. */
@Composable
private fun IdleContent(state: CitySearchUiState, onRecent: (NamedPlace) -> Unit) {
    val context = LocalContext.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            if (state.supported) {
                Message(stringResource(R.string.city_search_hint))
            } else {
                Problem(stringResource(R.string.city_search_not_supported), onRetry = null)
            }
        }
        if (state.recent.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.city_search_recent),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp)
                        .semantics { heading() }
                )
            }
            items(state.recent) { place ->
                CityRow(
                    title = placeLabel(context, place.name, place.countryCode, languageTag = place.languageTag),
                    subtitle = null,
                    onClick = { onRecent(place) }
                )
            }
        }
    }
}

@Composable
private fun CityList(cities: List<CityCandidate>, onCity: (CityCandidate) -> Unit) {
    val context = LocalContext.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)
    ) {
        items(cities) { city ->
            CityRow(
                title = city.name,
                subtitle = city.areaLabel(context),
                onClick = { onCity(city) }
            )
        }
    }
}

@Composable
private fun CityRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_location_city),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Searching() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 20.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.city_search_searching),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    )
}

/** A problem line with an optional Retry. */
@Composable
private fun Problem(text: String, onRetry: (() -> Unit)?) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(R.string.city_search_retry),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------ preview

@Composable
private fun CityPreviewPanel(
    selection: CitySelection,
    onUse: () -> Unit,
    onSearchAgain: () -> Unit
) {
    val context = LocalContext.current
    val place = selection.place
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(R.drawable.ic_location_city),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = placeLabel(
                                context, place.name, place.countryCode, selection.fallbackCountryName, place.languageTag
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() }
                        )
                        val preview = (selection.preview as? PreviewState.Ready)?.preview
                        if (preview != null) {
                            Text(
                                text = stringResource(R.string.city_preview_method, preview.method.toDisplayString(context)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                when (val previewState = selection.preview) {
                    PreviewState.Loading -> Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val loading = stringResource(R.string.city_preview_loading)
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(24.dp)
                                .semantics { contentDescription = loading },
                            strokeWidth = 2.dp
                        )
                    }

                    PreviewState.Unavailable -> Text(
                        text = stringResource(R.string.city_preview_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp)
                    )

                    is PreviewState.Ready -> {
                        Text(
                            text = stringResource(R.string.city_preview_today),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(top = 16.dp, bottom = 4.dp)
                                .semantics { heading() }
                        )
                        previewState.preview.times.forEachIndexed { index, (prayer, time) ->
                            if (index > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .semantics(mergeDescendants = true) {},
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = AlarmText.prayerName(context, prayer),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = AlarmText.time(context, time),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selection.saveFailed) {
            Text(
                text = stringResource(R.string.city_preview_save_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .padding(top = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        if (selection.saving) {
            Row(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.city_preview_saving),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Button(
            onClick = onUse,
            enabled = !selection.saving,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .heightIn(min = 48.dp)
        ) {
            Text(stringResource(R.string.city_preview_use))
        }
        TextButton(
            onClick = onSearchAgain,
            enabled = !selection.saving,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
        ) {
            Text(stringResource(R.string.city_preview_search_again))
        }
    }
}
