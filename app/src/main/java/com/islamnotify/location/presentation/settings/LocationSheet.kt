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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.islamnotify.R
import com.islamnotify.location.domain.model.NamedPlace

/**
 * The location sheet, from the home location chip: the same content as Screen.LocationSettings.
 * [onChooseCity] opens Screen.CitySearch; [onRecentPlace] (optional) opens
 * Screen.PlacePreview for an earlier place (location.presentation.placePreview). Both leave the
 * home screen: close the sheet first (the caller's flag), so it neither vanishes mid-animation
 * nor reappears on the way back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSheet(
    onDismiss: () -> Unit,
    onChooseCity: () -> Unit,
    onRecentPlace: ((NamedPlace) -> Unit)? = null
) {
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
            LocationSettingsContent(onChooseCity = onChooseCity, onRecentPlace = onRecentPlace)
        }
    }
}
