package com.islamnotify.main.presentation

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

@Composable
fun PermissionsReminderDialog(
    state: PermissionDialogState,
    onDismiss: () -> Unit,
    onDontAskAgain: () -> Unit,
    onLocationGranted: () -> Unit
) {
    val context = LocalContext.current

    val openNotificationSettings: () -> Unit = {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        )
    }

    val openAppDetailsSettings: () -> Unit = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
        )
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            onLocationGranted()
        }
    }

    val requestLocation: () -> Unit = {
        val activity = context.findActivity()
        // shouldShowRequestPermissionRationale is false once the permission is permanently
        // denied (post-onboarding it was already requested during the intro), so fall back
        // to the settings screen in that case; otherwise fire the runtime prompt.
        if (activity == null ||
            !ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        ) {
            openAppDetailsSettings()
        } else {
            locationLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.dialog_permissions_title),
                fontFamily = MainFont,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Text(
                    text = stringResource(R.string.dialog_permissions_message),
                    fontFamily = MainFont,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (state.locationMissing) {
                    PermissionRow(
                        title = stringResource(R.string.dialog_permissions_location),
                        description = stringResource(R.string.dialog_permissions_location_desc),
                        buttonText = stringResource(R.string.dialog_permissions_grant),
                        onAction = requestLocation
                    )
                }
                if (state.notificationMissing) {
                    PermissionRow(
                        title = stringResource(R.string.dialog_permissions_notification),
                        description = stringResource(R.string.dialog_permissions_notification_desc),
                        buttonText = stringResource(R.string.dialog_permissions_grant),
                        onAction = openNotificationSettings
                    )
                }
                if (state.batteryMissing) {
                    PermissionRow(
                        title = stringResource(R.string.dialog_permissions_battery),
                        description = stringResource(R.string.dialog_permissions_battery_desc),
                        buttonText = stringResource(R.string.dialog_permissions_grant),
                        onAction = openAppDetailsSettings
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDontAskAgain) {
                Text(
                    text = stringResource(R.string.dialog_permissions_dont_ask),
                    fontFamily = MainFont,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.dialog_permissions_cancel),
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

private fun Context.findActivity(): Activity? {
    var ctx: Context = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    buttonText: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = MainFont,
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                fontFamily = MainFont,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        OutlinedButton(
            onClick = onAction,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = buttonText,
                fontFamily = MainFont,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}
