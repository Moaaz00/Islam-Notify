package com.islamnotify.location.presentation.access

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.currentCompositeKeyHashCode
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle

/**
 * "Use my location" for any screen (intro, home header, location sheet and page).
 *
 * [useMyLocation] is the only entry: it takes whatever step stands in the way, then finds and saves
 * the position as the automatic location:
 * - no access yet: Android's dialog offering precise and approximate location;
 * - access blocked: the app's page in Android's settings, after one more request that Android
 *   refuses at once if it really is blocked (back from there, it carries on by itself);
 * - the phone's location off: Android's "Turn on location" dialog, or its location settings when
 *   no dialog is possible;
 * - then finding the position.
 *
 * So "Allow location" and "Turn on location" buttons both call [useMyLocation]. [state] says what
 * to show; it updates when the screen comes back (a problem fixed outside the app clears).
 */
@Stable
class LocationAccessController internal constructor(
    private val stateHolder: State<LocationAccessState>,
    private val onUse: () -> Unit
) {
    val state: LocationAccessState get() = stateHolder.value

    fun useMyLocation() = onUse()
}

@Composable
fun rememberLocationAccessController(
    // One per call site: two controllers on one screen (home header and location sheet) must not
    // share one command queue, or one could launch the other's dialog and lose its result.
    viewModel: LocationAccessViewModel = hiltViewModel(key = "LocationAccess:$currentCompositeKeyHashCode")
): LocationAccessController {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val activity = remember(context) { context.findActivity() }
    // Read right after each answer: it tells a refusal, a block and a dismissal apart.
    val rationale = rememberUpdatedState {
        activity?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.ACCESS_FINE_LOCATION) ||
                ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.ACCESS_COARSE_LOCATION)
        } ?: false
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        viewModel.onPermissionResult(granted, rationale.value())
    }
    val appSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onAppSettingsClosed(rationale.value())
    }
    val locationSwitch = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.onLocationSwitchClosed(rationale.value())
    }
    val locationSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onLocationSwitchClosed(rationale.value())
    }

    // Only while the screen is visible: a dialog can't be shown from the background.
    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.commands.collect { command ->
                try {
                    when (command) {
                        // Request fine + coarse together so Android 12+ offers Precise and Approximate.
                        LocationAccessCommand.RequestPermission ->
                            permission.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                )
                            )
                        LocationAccessCommand.OpenAppSettings -> appSettings.launch(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(Uri.fromParts("package", context.packageName, null))
                        )
                        is LocationAccessCommand.TurnOnLocation ->
                            locationSwitch.launch(IntentSenderRequest.Builder(command.resolution).build())
                        LocationAccessCommand.OpenLocationSettings ->
                            locationSettings.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                    }
                } catch (_: ActivityNotFoundException) {
                    viewModel.onCommandFailed(command)
                }
            }
        }
    }

    DisposableEffect(viewModel) {
        onDispose {
            // Rotation re-registers the launchers and the result still arrives; leaving doesn't.
            if (activity?.isChangingConfigurations != true) viewModel.onScreenGone()
        }
    }

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh(rationale.value())
        onPauseOrDispose { }
    }

    val state = viewModel.state.collectAsStateWithLifecycle()
    return remember(viewModel) {
        LocationAccessController(state) { viewModel.useMyLocation(rationale.value()) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
