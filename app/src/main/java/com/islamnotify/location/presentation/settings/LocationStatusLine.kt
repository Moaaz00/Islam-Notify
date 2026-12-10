package com.islamnotify.location.presentation.settings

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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.islamnotify.R

/**
 * The problem with its fix, or the progress while finding (location sheet and page, intro). Every
 * fix is "Use my location": [onFix].
 */
@Composable
internal fun LocationStatusLine(status: LocationStatus, onFix: () -> Unit, modifier: Modifier = Modifier) {
    val finding = status == LocationStatus.FINDING
    Surface(
        color = if (finding) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
        contentColor = if (finding) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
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
                TextButton(onClick = onFix) {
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
