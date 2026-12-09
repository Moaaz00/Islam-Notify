package com.islamnotify.main.presentation

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.islamnotify.R
import com.islamnotify.location.domain.model.LocationFailureCause

@Composable
fun LoadingDialog() {
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                text = stringResource(R.string.dialog_loading_title),
                fontFamily = MainFont,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.dialog_loading_message),
                    fontFamily = MainFont,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {},
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun PrayerErrorDialog(onRetry: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                text = stringResource(R.string.dialog_prayer_error_title),
                fontFamily = MainFont,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                text = stringResource(R.string.dialog_prayer_error_message),
                fontFamily = MainFont,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onRetry) {
                Text(
                    text = stringResource(R.string.dialog_retry),
                    fontFamily = MainFont,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
fun LocationErrorDialog(
    cause: LocationFailureCause,
    onRetry: () -> Unit
) {
    val context = LocalContext.current

    val message = when (cause) {
        LocationFailureCause.PERMISSION_DENIED -> stringResource(R.string.dialog_location_permission_denied_message)
        LocationFailureCause.GPS_DISABLED -> stringResource(R.string.dialog_location_gps_disabled_message)
        LocationFailureCause.GENERIC_ERROR -> stringResource(R.string.dialog_location_generic_error_message)
    }

    val confirmLabel = when (cause) {
        LocationFailureCause.PERMISSION_DENIED -> stringResource(R.string.dialog_open_settings)
        LocationFailureCause.GPS_DISABLED -> stringResource(R.string.dialog_enable_gps)
        LocationFailureCause.GENERIC_ERROR -> stringResource(R.string.dialog_retry)
    }

    val onConfirm: () -> Unit = when (cause) {
        LocationFailureCause.PERMISSION_DENIED -> ({
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
            )
        })
        LocationFailureCause.GPS_DISABLED -> ({
            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        })
        LocationFailureCause.GENERIC_ERROR -> onRetry
    }

    val tryAgainLabel = stringResource(R.string.dialog_try_again)

    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                text = stringResource(R.string.dialog_location_error_title),
                fontFamily = MainFont,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                text = message,
                fontFamily = MainFont,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    fontFamily = MainFont,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        dismissButton = when (cause) {
            LocationFailureCause.PERMISSION_DENIED,
            LocationFailureCause.GPS_DISABLED -> {
                {
                    TextButton(onClick = onRetry) {
                        Text(
                            text = tryAgainLabel,
                            fontFamily = MainFont,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            LocationFailureCause.GENERIC_ERROR -> null
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

