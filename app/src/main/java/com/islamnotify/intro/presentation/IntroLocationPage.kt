package com.islamnotify.intro.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.islamnotify.R
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.presentation.access.LocationAccessController
import com.islamnotify.location.presentation.label
import com.islamnotify.location.presentation.labelRes
import com.islamnotify.location.presentation.settings.LocationStatusLine
import com.islamnotify.settings.presentation.toDisplayString

/**
 * 3 · Location: required. "Use my location" (approximate access, then the automatic place) or
 * "Choose a city" (the city search; no access needed). A saved place shows as done, whichever
 * way it came, and lets the intro go on.
 */
@Composable
internal fun LocationPage(
    state: IntroUiState,
    controller: LocationAccessController,
    onUseMyLocation: () -> Unit,
    onChooseCity: () -> Unit
) {
    val place = state.place
    val trying = IntroRules.tryingAutomatic(state.automaticTappedAt, place?.location?.mode, place?.location?.updatedAt)
    val status = IntroRules.locationStatus(controller.state, trying)
    val selected = IntroRules.selectedWay(trying, place?.location?.mode)

    IntroPageColumn {
        PageTitle(
            text = stringResource(R.string.intro_location_title),
            subtitle = stringResource(R.string.intro_location_text)
        )
        Spacer(Modifier.height(24.dp))
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WayCard(
                icon = painterResource(R.drawable.ic_my_location),
                title = stringResource(R.string.intro_location_automatic_title),
                badge = stringResource(R.string.intro_location_recommended),
                text = stringResource(R.string.intro_location_automatic_text),
                selected = selected == LocationWay.AUTOMATIC,
                againLabel = stringResource(R.string.location_action_retry),
                onClick = onUseMyLocation
            )
            WayCard(
                icon = rememberVectorPainter(Icons.Filled.Search),
                title = stringResource(R.string.intro_location_city_title),
                badge = null,
                text = stringResource(R.string.intro_location_city_text),
                selected = selected == LocationWay.CITY,
                againLabel = stringResource(R.string.location_change),
                onClick = onChooseCity
            )
        }
        if (place != null) {
            Spacer(Modifier.height(16.dp))
            SavedPlace(place, onChange = onChooseCity)
        }
        // The status line announces its own changes (a live region).
        if (status != null) {
            Spacer(Modifier.height(16.dp))
            LocationStatusLine(status, onFix = onUseMyLocation)
        }
        if (place == null && status == null) {
            Spacer(Modifier.height(16.dp))
            PageNote(stringResource(R.string.intro_location_note))
        }
    }
}

@Composable
private fun WayCard(
    icon: Painter,
    title: String,
    badge: String?,
    text: String,
    selected: Boolean,
    againLabel: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outline.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            // A selected radio button has no click for TalkBack, but a re-tap still works (tries to find the
            // place again, or opens the search): the same as an action named for it.
            .semantics {
                if (selected) customActions = listOf(CustomAccessibilityAction(againLabel) { onClick(); true })
            }
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                    if (badge != null) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
                )
            }
        }
    }
}

/** The saved place, done: "Cairo, Egypt" and where its times come from; a chosen city can be changed. */
@Composable
private fun SavedPlace(place: IntroPlace, onChange: () -> Unit) {
    val context = LocalContext.current
    val location = place.location
    val chosenCity = location.mode == LocationMode.CHOSEN_CITY
    val method = place.method?.toDisplayString(context)
    val subtitle = when {
        method == null -> stringResource(location.mode.labelRes())
        chosenCity -> stringResource(R.string.location_chosen_city_method, method)
        else -> stringResource(R.string.intro_location_automatic_method, method)
    }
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
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(
                Modifier
                    .weight(1f)
                    // Announced when it appears or changes (found, or a city chosen).
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            ) {
                Text(
                    text = location.label(context, withCountry = true),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (chosenCity) {
                TextButton(onClick = onChange) {
                    Text(stringResource(R.string.location_change), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
