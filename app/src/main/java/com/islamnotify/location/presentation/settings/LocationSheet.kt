package com.islamnotify.location.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.location.domain.model.NamedPlace

/**
 * The location sheet, from the home location chip: the same content as Screen.LocationSettings.
 * [onChooseCity] opens Screen.CitySearch; [onRecentPlace] (optional) opens
 * Screen.PlacePreview for an earlier place (location.presentation.placePreview). Both leave the
 * home screen: close the sheet first (the caller's flag), so it neither vanishes mid-animation
 * nor reappears on the way back.
 *
 * The sheet opens only once its content is loaded: it takes its height from its first layout, and
 * content arriving during the open animation was left below the screen edge, under the navigation bar
 * (or left a gap when it got shorter). [viewModel] outlives the sheet and keeps its last state, so on
 * each opening the sheet asks it to read again ([LocationSettingsViewModel.reload]) and waits for a
 * state from that read: opened again right after the place or mode changed, it never measures the old
 * content. The mark is saved, so after a rotation the sheet shows the state it already has at once.
 * Content taller than the screen (large font, small phone, landscape) scrolls, and ends above the
 * navigation bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSheet(
    onDismiss: () -> Unit,
    onChooseCity: () -> Unit,
    onRecentPlace: ((NamedPlace) -> Unit)? = null,
    viewModel: LocationSettingsViewModel = hiltViewModel()
) {
    val openedMark = rememberSaveable { viewModel.reload() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (!LocationSheetRules.sheetReady(state.loaded, state.readMark, openedMark)) return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.location_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .padding(bottom = 12.dp)
                    .semantics { heading() }
            )
            LocationSettingsContent(onChooseCity = onChooseCity, onRecentPlace = onRecentPlace, viewModel = viewModel)
        }
    }
}
