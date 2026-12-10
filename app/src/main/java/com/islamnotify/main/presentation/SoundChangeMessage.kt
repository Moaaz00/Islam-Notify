package com.islamnotify.main.presentation

import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.islamnotify.R
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.domain.SoundStates
import kotlinx.coroutines.delay

/** The one short message the home list shows after a tap on a sound button. */
sealed interface SoundMessage {
    /** Changes with every tap, so the hide timer restarts. */
    val id: Long

    /** The prayer's sound changed to [state], the state that was saved. */
    data class Changed(
        val prayerType: PrayerTypes,
        val state: SoundStates,
        override val id: Long
    ) : SoundMessage

    /** The button is greyed: the Azan switch in Settings is off. */
    data class AzanOff(override val id: Long) : SoundMessage
}

/** How long the message stays after the last tap (longer when TalkBack asks for it). */
private const val SOUND_MESSAGE_MS = 2_000L

/** The name of a sound state, as used in the message and by TalkBack. */
@StringRes
fun soundStateLabel(state: SoundStates): Int = when (state) {
    SoundStates.AZAN -> R.string.home_sound_azan
    SoundStates.NOTIFY -> R.string.home_sound_notify
    SoundStates.MUTE -> R.string.home_sound_silent
    // Never a home row's state; named for completeness.
    SoundStates.IQAMA -> R.string.iqama_name
}

/**
 * A snackbar-style message, no action. Each tap replaces it (never a queue); it hides
 * [SOUND_MESSAGE_MS] after the last one, and when the screen is left.
 */
@Composable
fun SoundChangeMessage(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val message by viewModel.soundMessage.collectAsState()
    val context = LocalContext.current
    val accessibilityManager = LocalAccessibilityManager.current
    val activity = LocalActivity.current

    val current = message
    LaunchedEffect(current?.id) {
        if (current == null) return@LaunchedEffect
        val timeout = accessibilityManager?.calculateRecommendedTimeoutMillis(
            SOUND_MESSAGE_MS, containsIcons = false, containsText = true, containsControls = false
        ) ?: SOUND_MESSAGE_MS
        delay(timeout)
        viewModel.clearSoundMessage(current.id)
    }
    // Leaving the screen ends the message; a rotation keeps it (the timer above restarts).
    DisposableEffect(viewModel) {
        onDispose {
            if (activity?.isChangingConfigurations != true) viewModel.clearSoundMessage()
        }
    }

    val text = when (current) {
        is SoundMessage.Changed -> stringResource(
            R.string.home_sound_message,
            formatPrayerType(context, current.prayerType),
            stringResource(soundStateLabel(current.state))
        )
        is SoundMessage.AzanOff -> stringResource(R.string.home_sound_azan_off)
        null -> null
    }
    // AnimatedContent keeps the previous text while it fades out; a new tap cross-fades.
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "soundMessage"
    ) { shown ->
        if (shown != null) {
            Snackbar(
                // The bottom bar already sits below; in landscape keep clear of a side
                // navigation bar or cutout.
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .fillMaxWidth()
                    .padding(12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Text(text = shown, fontFamily = MainFont)
            }
        }
    }
}
