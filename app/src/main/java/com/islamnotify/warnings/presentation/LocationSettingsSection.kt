package com.islamnotify.warnings.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.location.presentation.label
import com.islamnotify.location.presentation.labelRes
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.settings.presentation.SettingsSection
import com.islamnotify.warnings.domain.StatusMonitor
import com.islamnotify.warnings.domain.StatusProblem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/**
 * Settings' Location section (Plan 2 §6): the place the times are for and where it comes from,
 * or that it hasn't updated. [onOpen] opens the app's location settings.
 */
@Composable
fun LocationSettingsSection(onOpen: () -> Unit, viewModel: LocationSectionViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle(initialValue = null)
    val saved = state?.saved
    val summary = if (saved == null) {
        stringResource(R.string.warnings_settings_location_none)
    } else {
        val where = state?.notUpdating?.let {
            stringResource(R.string.warnings_settings_location_not_updating, sinceDayText(context, it.since))
        } ?: stringResource(saved.mode.labelRes())
        stringResource(R.string.warnings_settings_location_summary, saved.label(context, withCountry = true), where)
    }
    SettingsSection(title = stringResource(R.string.warnings_settings_location_section)) {
        // Like the other Settings rows, with the location pin in front.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_location_pin),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f).padding(end = 24.dp)) {
                Text(
                    text = stringResource(R.string.warnings_settings_location_row),
                    fontFamily = MainFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp,
                    lineHeight = 24.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = summary,
                    fontFamily = MainFont,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_settings_navigation_arrow),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@HiltViewModel
class LocationSectionViewModel @Inject constructor(
    locationRepository: LocationRepository,
    monitor: StatusMonitor
) : ViewModel() {

    data class State(val saved: SavedLocation?, val notUpdating: StatusProblem.LocationNotUpdating?)

    val state: Flow<State> = combine(locationRepository.observeSavedLocation(), monitor.locationNotUpdating, ::State)
}
