package com.islamnotify.alarm.presentation

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.islamnotify.alarm.data.AlarmRingingService
import com.islamnotify.alarm.data.AlarmRingingSession
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import java.time.ZonedDateTime
import javax.inject.Inject

/**
 * The full-screen ringing UI. Shown over the lock screen without unlocking, turns the screen on,
 * ignores Back. Volume keys snooze (or do nothing when snoozing isn't possible), so a pocket press
 * can never stop the alarm. Closes itself when the ring ends.
 *
 * A plain ComponentActivity, not AppCompat: it can run before the first unlock after a restart,
 * when AppCompat's locale storage (a file in credential-protected storage) can't be read and
 * would leave the app's language wrong for the whole process. The in-app language is applied by
 * hand instead (Android 13+ does it for every activity anyway).
 */
@AndroidEntryPoint
class AlarmRingingActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(withAppLanguage(newBase))
    }

    /** Below Android 13: the in-app language AppCompat already knows in this process, if any (no I/O). */
    private fun withAppLanguage(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val locale = AppCompatDelegate.getApplicationLocales()[0] ?: return base
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        return base.createConfigurationContext(config)
    }

    @Inject lateinit var session: AlarmRingingSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this) { /* only Snooze or Stop end the ring */ }

        setContent {
            val sessionState by session.state.collectAsState()
            // An ending ring closes the screen right away (outcomes are saved in the background).
            val state = sessionState?.takeIf { !it.ending && it.alarms.isNotEmpty() }
            val seenState = remember { mutableStateOf(false) }
            val now by produceState(ZonedDateTime.now()) {
                while (true) {
                    value = ZonedDateTime.now()
                    delay(1_000)
                }
            }

            LaunchedEffect(state == null) {
                if (state != null) {
                    seenState.value = true
                } else {
                    // Opened from the notification just before the alarm was loaded: give it a
                    // moment. Once a ring was shown and is gone, close right away.
                    if (!seenState.value) delay(STARTUP_GRACE_MS)
                    val latest = session.state.value
                    if (latest == null || latest.ending) finish()
                }
            }

            state?.let { current ->
                RingingScreen(
                    state = current,
                    now = now,
                    onShorterSnooze = { session.adjustSnooze(-1) },
                    onLongerSnooze = { session.adjustSnooze(+1) },
                    onSnooze = { AlarmRingingService.send(this, AlarmRingingService.ACTION_SNOOZE) },
                    onStop = { AlarmRingingService.send(this, AlarmRingingService.ACTION_STOP) }
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event?.repeatCount == 0 && session.state.value?.canSnooze == true) {
                AlarmRingingService.send(this, AlarmRingingService.ACTION_SNOOZE)
            }
            return true // consumed either way
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun showOverLockScreen() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private companion object {
        const val STARTUP_GRACE_MS = 4_000L
    }
}
