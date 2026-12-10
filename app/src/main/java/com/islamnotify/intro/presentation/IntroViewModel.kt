package com.islamnotify.intro.presentation

import android.Manifest
import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.common.domain.PermissionAskRules
import com.islamnotify.common.domain.PermissionHistory
import com.islamnotify.intro.data.PermissionHistoryStore
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.main.domain.MainPreferencesRepository
import com.islamnotify.notification.domain.NotificationWork
import com.islamnotify.prayer_times.data.PrayerDataStore
import com.islamnotify.sounds.data.PrayerSounds
import com.islamnotify.sounds.domain.PrayerSoundTypes
import com.islamnotify.sounds.domain.SoundsWork
import com.islamnotify.ui.theme.AppThemeTypes
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class IntroViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val savedStateHandle: SavedStateHandle,
    private val mainPreferencesRepository: MainPreferencesRepository,
    locationRepository: LocationRepository,
    prayerDataStore: PrayerDataStore,
    soundsWork: SoundsWork,
    private val notificationWork: NotificationWork,
    private val historyStore: PermissionHistoryStore,
    private val previewSource: NotificationPreviewSource,
    private val crashReporter: CrashReporter
) : ViewModel() {

    private val pages: List<IntroPage> =
        savedStateHandle.get<ArrayList<String>>(KEY_PAGES)?.map(IntroPage::valueOf)
            ?: IntroRules.pages(Build.VERSION.SDK_INT, notificationsAllowed()).also { pages ->
                savedStateHandle[KEY_PAGES] = ArrayList(pages.map { it.name })
            }

    private val place = locationRepository.observeSavedLocation()
        .catch { e ->
            crashReporter.recordNonFatal(e)
            emit(null)
        }
        .flatMapLatest { location ->
            if (location == null) {
                flowOf(null)
            } else {
                // Read only (no saving): the method the place's times use.
                prayerDataStore.getPrayerConfig(location.countryCode)
                    .map { IntroPlace(location, it.method) }
                    .catch { e ->
                        crashReporter.recordNonFatal(e)
                        emit(IntroPlace(location, null))
                    }
            }
        }

    private val azanSound = soundsWork.getSoundsConfig()
        .map { PrayerSounds.decode(context, it.azanSoundUriString, PrayerSoundTypes.AZAN) }
        .catch { e ->
            crashReporter.recordNonFatal(e)
            emit(PrayerSounds.defaultSound(context, PrayerSoundTypes.AZAN))
        }

    private val notificationHistory = MutableStateFlow(PermissionHistory.NEVER_REFUSED)

    /** One notification answer or check at a time: each reads and saves the history. */
    private val notificationMutex = Mutex()

    /** True once Start has saved the intro as done: the activity on screen then opens the app. */
    val done: StateFlow<Boolean> = savedStateHandle.getStateFlow(KEY_DONE, false)

    private var finishing = false

    val state: StateFlow<IntroUiState> = combine(
        place,
        savedStateHandle.getStateFlow<Long?>(KEY_AUTOMATIC_TAPPED_AT, null),
        savedStateHandle.getStateFlow(KEY_NOTIFICATIONS, NotificationAnswer.NOT_ASKED.name),
        notificationHistory,
        azanSound
    ) { place, automaticTappedAt, answer, history, azan ->
        IntroUiState(
            pages = pages,
            loaded = true,
            place = place,
            automaticTappedAt = automaticTappedAt,
            notificationAnswer = NotificationAnswer.valueOf(answer),
            notificationHistory = history,
            azanSound = azan
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), IntroUiState(pages))

    init {
        if (IntroPage.NOTIFICATIONS in pages) {
            viewModelScope.launch {
                notificationMutex.withLock { notificationHistory.value = historyStore.notifications() }
            }
        }
    }

    /** Read the saved theme synchronously so the intro is themed from the first frame. */
    fun initialTheme(): AppThemeTypes = runBlocking {
        mainPreferencesRepository.getConfig().first().theme
    }

    fun onUseMyLocation() {
        savedStateHandle[KEY_AUTOMATIC_TAPPED_AT] = System.currentTimeMillis()
    }

    /** The notification page's picture for [place], in the app's current language. */
    suspend fun notificationPreview(place: SavedLocation): Notification? = previewSource.build(place)

    fun onNotificationPreviewFailed(e: Throwable) = crashReporter.recordNonFatal(e)

    /** The answer to Android's notification question, with its rationale flag read right after. */
    fun onNotificationResult(granted: Boolean, rationale: Boolean) {
        viewModelScope.launch {
            notificationMutex.withLock {
                val answer = PermissionAskRules.afterRequest(granted, rationale, historyStore.notifications())
                historyStore.saveNotifications(answer.history)
                notificationHistory.value = answer.history
                savedStateHandle[KEY_NOTIFICATIONS] = IntroRules.afterRequest(answer.outcome).name
            }
            if (granted) postNotification()
        }
    }

    /** The notification page was shown or came back: it may have been allowed in Android's settings. */
    fun onNotificationCheck(granted: Boolean, rationale: Boolean) {
        viewModelScope.launch {
            var turnedOn = false
            notificationMutex.withLock {
                val stored = historyStore.notifications()
                val history = PermissionAskRules.afterCheck(granted, rationale, stored)
                if (history != stored) historyStore.saveNotifications(history)
                notificationHistory.value = history
                val before = NotificationAnswer.valueOf(savedStateHandle[KEY_NOTIFICATIONS] ?: NotificationAnswer.NOT_ASKED.name)
                val after = IntroRules.afterCheck(before, granted)
                savedStateHandle[KEY_NOTIFICATIONS] = after.name
                turnedOn = after == NotificationAnswer.ON && before != NotificationAnswer.ON
            }
            if (turnedOn) postNotification()
        }
    }

    /** Start: saves the intro as done for good, then sets [done]. */
    fun finish() {
        if (finishing) return
        finishing = true
        viewModelScope.launch {
            try {
                mainPreferencesRepository.saveConfig { it.copy(showIntro = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The app still opens; the intro only shows again on the next start.
                crashReporter.recordNonFatal(e)
            }
            savedStateHandle[KEY_DONE] = true
        }
    }

    /**
     * Shows the prayer notification at once, when it is switched on in Settings (it is by default).
     * Not cancelled when the intro closes (Start right after allowing): a cancelled run would
     * remove the notification again.
     */
    private suspend fun postNotification() {
        withContext(NonCancellable) {
            try {
                if (notificationWork.isEnabled().first()) notificationWork.startWork()
            } catch (e: Exception) {
                crashReporter.recordNonFatal(e)
            }
        }
    }

    private fun notificationsAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val KEY_PAGES = "intro_pages"
        const val KEY_AUTOMATIC_TAPPED_AT = "intro_automatic_tapped_at"
        const val KEY_DONE = "intro_done"
        const val KEY_NOTIFICATIONS = "intro_notifications"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
