package com.islamnotify.intro.presentation

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.islamnotify.R
import com.islamnotify.common.domain.PermissionAskRules
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.warnings.presentation.StatusFixes

/**
 * 4 · Notifications (Android 13+, only while not allowed when the intro started): the real prayer
 * notification for the saved place, and Android's question. Optional: Next works either way.
 * Allowed, the notification is posted at once; blocked, the button opens the app's notification
 * settings, and the page picks up the change when it comes back.
 */
@Composable
internal fun NotificationsPage(
    state: IntroUiState,
    preview: suspend (SavedLocation) -> Notification?,
    onPreviewFailed: (Throwable) -> Unit,
    onResult: (granted: Boolean, rationale: Boolean) -> Unit,
    onCheck: (granted: Boolean, rationale: Boolean) -> Unit
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    fun rationale() = activity?.shouldShowNotificationRationale() ?: false

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onResult(granted, rationale())
    }
    LifecycleResumeEffect(Unit) {
        onCheck(granted(), rationale())
        onPauseOrDispose { }
    }

    // Built again only when the place's coordinates, name, country, or app language change —
    // not when a background worker writes a newer timestamp for the same place.
    val locale = LocalConfiguration.current.locales[0]
    val location = state.place?.location
    val previewKey = location?.let {
        NotificationPreviewKey(
            latitude = it.latitude,
            longitude = it.longitude,
            name = it.name,
            countryCode = it.countryCode,
            languageTag = locale.toLanguageTag()
        )
    }
    val notification by produceState<Notification?>(null, previewKey) {
        value = location?.let { preview(it) }
    }

    IntroPageColumn {
        PageTitle(stringResource(R.string.intro_notifications_title))
        Spacer(Modifier.height(24.dp))
        notification?.let {
            PrayerNotificationPreview(it, onFailed = onPreviewFailed)
            Spacer(Modifier.height(16.dp))
        }
        PageNote(stringResource(R.string.intro_notifications_text))
        Spacer(Modifier.height(20.dp))
        when (state.notificationAnswer) {
            NotificationAnswer.NOT_ASKED -> {
                Button(
                    onClick = {
                        if (PermissionAskRules.isBlocked(granted(), rationale(), state.notificationHistory)) {
                            StatusFixes.openNotificationSettings(context)
                        } else {
                            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.intro_notifications_allow))
                }
                Spacer(Modifier.height(10.dp))
                PageNote(stringResource(R.string.intro_notifications_note))
            }
            NotificationAnswer.ON -> AnswerLine(on = true, text = stringResource(R.string.intro_notifications_on))
            NotificationAnswer.OFF -> AnswerLine(on = false, text = stringResource(R.string.intro_notifications_off))
        }
    }
}

private fun Activity.shouldShowNotificationRationale(): Boolean =
    shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

@Composable
private fun AnswerLine(on: Boolean, text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (on) colors.primaryContainer else colors.surfaceVariant,
        contentColor = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (on) Icons.Filled.CheckCircle else Icons.Filled.Info,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(text = text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
