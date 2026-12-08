package com.islamnotify.alarm.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont

/** The Alarms tab. Temporary content until the alarm list lands (next phase). */
@Composable
fun AlarmsRoute() {
    Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.tab_alarms),
            style = MaterialTheme.typography.titleLarge,
            fontFamily = MainFont,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}
