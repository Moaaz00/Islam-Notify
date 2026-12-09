package com.islamnotify.location.presentation.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.text.BidiFormatter
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.domain.model.NamedPlace
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.location.presentation.access.LocationAccessController
import com.islamnotify.location.presentation.access.rememberLocationAccessController
import com.islamnotify.location.presentation.label
import com.islamnotify.location.presentation.labelRes
import com.islamnotify.location.presentation.placeLabel
import com.islamnotify.settings.presentation.toDisplayString
import com.islamnotify.warnings.presentation.sinceDayText
import kotlinx.coroutines.delay

/**
 * The location sheet's and page's content: Automatic or a chosen city, the place and how fresh it
 * is, and what to do when it can't update. Choosing a city changes the mode only on "Use this
 * city" (in [onChooseCity]'s screen); Automatic takes effect only once a position is found, and
 * until then the chosen city stays, with the progress or the problem under it.
 *
 * [onRecentPlace] previews an earlier place; without it the Recent chips are not shown.
 */
@Composable
fun LocationSettingsContent(
    onChooseCity: () -> Unit,
    onRecentPlace: ((NamedPlace) -> Unit)?,
    modifier: Modifier = Modifier,
    viewModel: LocationSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val controller = rememberLocationAccessController()

    var approximateOnly by remember { mutableStateOf(hasApproximateAccessOnly(context)) }
    // The card's "Updated 5 min ago" moves on while the screen is open, and after the phone
    // sleeps (delay() doesn't count deep sleep).
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(MINUTE_MS)
            now = System.currentTimeMillis()
        }
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        now = System.currentTimeMillis()
        approximateOnly = hasApproximateAccessOnly(context)
        onPauseOrDispose { }
    }
    // Finding, a dialog or a settings page may have just fixed (or found) a problem.
    LaunchedEffect(controller.state) { viewModel.refresh() }

    if (!state.loaded) return
    val saved = state.saved
    val city = saved?.takeIf { it.mode == LocationMode.CHOSEN_CITY }
    val chosenCity = city != null
    // Set by tapping Automatic here: only then does a chosen city show what stood in the way.
    var automaticRequested by rememberSaveable { mutableStateOf(false) }
    val status = LocationSheetRules.status(saved?.mode, controller.state, state.accessProblem, automaticRequested)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ModeSwitch(
            chosenCity = chosenCity,
            onAutomatic = {
                if (chosenCity) {
                    automaticRequested = true
                    controller.useMyLocation()
                }
            },
            onChooseCity = { if (!chosenCity) onChooseCity() }
        )

        if (city != null) {
            PlaceCard(
                icon = R.drawable.ic_location_city,
                title = city.label(context, withCountry = true),
                subtitle = state.method?.let { stringResource(R.string.location_chosen_city_method, it.toDisplayString(context)) }
                    ?: stringResource(LocationMode.CHOSEN_CITY.labelRes()),
                action = stringResource(R.string.location_change) to onChooseCity
            )
            if (status != null) StatusLine(status, controller)
            if (onRecentPlace != null && state.recent.isNotEmpty()) {
                RecentPlaces(state.recent, onRecentPlace)
            }
            Note(stringResource(R.string.location_chosen_city_note, city.label(context, withCountry = false)))
        } else {
            PlaceCard(
                icon = R.drawable.ic_location_pin,
                title = saved?.label(context, withCountry = true) ?: stringResource(R.string.location_none),
                subtitle = saved?.let { ageText(context, it, now, state.accessProblem != null, approximateOnly) },
                action = null
            )
            // One status call: TalkBack keeps its place and announces "Finding…" turning into
            // the result.
            if (status != null) StatusLine(status, controller)
            if (status == null || status == LocationStatus.FINDING) {
                // Stays (disabled) while finding, so focus isn't lost from under the user.
                OutlinedButton(
                    onClick = controller::useMyLocation,
                    enabled = status == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.location_update_now))
                }
                Note(stringResource(R.string.location_automatic_note))
            } else {
                Note(stringResource(R.string.location_or_choose_city))
            }
        }
    }
}

@Composable
private fun ModeSwitch(chosenCity: Boolean, onAutomatic: () -> Unit, onChooseCity: () -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = !chosenCity,
            onClick = onAutomatic,
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(stringResource(R.string.location_mode_automatic))
        }
        SegmentedButton(
            selected = chosenCity,
            onClick = onChooseCity,
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(stringResource(R.string.city_search_title))
        }
    }
}

@Composable
private fun PlaceCard(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String?,
    action: Pair<String, () -> Unit>?
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(
                Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) { }
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (action != null) {
                TextButton(onClick = action.second) {
                    Text(action.first, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** The problem with its fix, or the progress while finding. Every fix is "Use my location". */
@Composable
private fun StatusLine(status: LocationStatus, controller: LocationAccessController) {
    val finding = status == LocationStatus.FINDING
    Surface(
        color = if (finding) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
        contentColor = if (finding) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (finding) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            } else {
                Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(status.textRes()),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
            status.actionRes()?.let { action ->
                TextButton(onClick = controller::useMyLocation) {
                    Text(
                        text = stringResource(action),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentPlaces(recent: List<NamedPlace>, onRecentPlace: (NamedPlace) -> Unit) {
    val context = LocalContext.current
    val locale = context.resources.configuration.locales[0]
    Column {
        Text(
            text = stringResource(R.string.city_search_recent),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() }
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            recent.forEach { place ->
                // The chip shows the name; TalkBack also gets the country, to tell places apart.
                val fullName = placeLabel(context, place.name, place.countryCode)
                SuggestionChip(
                    onClick = { onRecentPlace(place) },
                    label = { Text(BidiFormatter.getInstance(locale).unicodeWrap(place.name)) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = fullName }
                )
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun LocationStatus.textRes(): Int = when (this) {
    LocationStatus.FINDING -> R.string.location_status_finding
    LocationStatus.OFF -> R.string.location_status_off
    LocationStatus.NOT_ALLOWED -> R.string.location_status_not_allowed
    LocationStatus.BLOCKED -> R.string.location_status_blocked
    LocationStatus.NOT_FOUND -> R.string.location_status_not_found
}

private fun LocationStatus.actionRes(): Int? = when (this) {
    LocationStatus.FINDING -> null
    LocationStatus.OFF -> R.string.location_action_turn_on
    LocationStatus.NOT_ALLOWED -> R.string.location_action_allow
    LocationStatus.BLOCKED -> R.string.location_action_settings
    LocationStatus.NOT_FOUND -> R.string.location_action_retry
}

/** "Updated 5 min ago · approximate", or "Not updated since Tuesday". */
@Composable
private fun ageText(context: Context, saved: SavedLocation, now: Long, accessProblem: Boolean, approximateOnly: Boolean): String {
    val text = when (val age = LocationSheetRules.age(saved.updatedAt, now, saved.mode, accessProblem)) {
        PlaceAge.JustNow -> stringResource(R.string.location_updated_just_now)
        is PlaceAge.Minutes -> pluralStringResource(R.plurals.location_updated_minutes, age.count, age.count)
        is PlaceAge.Hours -> pluralStringResource(R.plurals.location_updated_hours, age.count, age.count)
        is PlaceAge.Days -> pluralStringResource(R.plurals.location_updated_days, age.count, age.count)
        is PlaceAge.NotUpdatedSince -> return stringResource(
            R.string.warnings_settings_location_not_updating,
            BidiFormatter.getInstance(context.resources.configuration.locales[0])
                .unicodeWrap(sinceDayText(context, age.since))
        )
    }
    return if (approximateOnly) stringResource(R.string.location_updated_approximate, text) else text
}

/** Approximate location allowed, precise not: positions are only roughly where the phone is. */
private fun hasApproximateAccessOnly(context: Context): Boolean {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return granted(Manifest.permission.ACCESS_COARSE_LOCATION) && !granted(Manifest.permission.ACCESS_FINE_LOCATION)
}

private const val MINUTE_MS = 60_000L
