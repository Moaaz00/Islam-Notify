package com.islamnotify.intro.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.text.BidiFormatter
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.islamnotify.R
import com.islamnotify.alarm.presentation.rememberSoundName
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.presentation.label

/**
 * 5 · Ready: what was set up (the place, notifications, the Azan sound) and the sound-icon tip.
 * Start, in the bottom bar, finishes the intro.
 */
@Composable
internal fun ReadyPage(state: IntroUiState) {
    val context = LocalContext.current
    val bidi = BidiFormatter.getInstance(context.resources.configuration.locales[0])

    // Read again whenever the page shows: also covers Android 12 and older, and a change made in
    // Android's settings meanwhile.
    var notificationsOn by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleResumeEffect(state.notificationAnswer) {
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }

    IntroPageColumn {
        PageTitle(stringResource(R.string.intro_ready_title))
        Spacer(Modifier.height(28.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            state.place?.location?.let { location ->
                val name = location.label(context, withCountry = false)
                ReadyLine(
                    done = true,
                    text = stringResource(
                        if (location.mode == LocationMode.CHOSEN_CITY) R.string.intro_ready_location_chosen_city
                        else R.string.intro_ready_location_automatic,
                        name
                    )
                )
            }
            ReadyLine(
                done = notificationsOn,
                text = stringResource(if (notificationsOn) R.string.intro_ready_notifications_on else R.string.intro_ready_notifications_off),
                hint = if (notificationsOn) null else stringResource(R.string.intro_ready_notifications_off_hint)
            )
            state.azanSound?.let { sound ->
                ReadyLine(
                    done = true,
                    text = stringResource(R.string.intro_ready_azan, bidi.unicodeWrap(rememberSoundName(sound))),
                    hint = stringResource(R.string.intro_ready_azan_hint)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        SoundTip()
    }
}

@Composable
private fun ReadyLine(done: Boolean, text: String, hint: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (done) Icons.Filled.CheckCircle else Icons.Filled.Info,
            contentDescription = null,
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** The home screen's three sound icons (Azan, short sound, silent) and what tapping one does. */
@Composable
private fun SoundTip() {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf(R.drawable.ic_sounds_loud, R.drawable.ic_sounds_notify, R.drawable.ic_sounds_mute).forEach {
                    Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.intro_ready_tip),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
