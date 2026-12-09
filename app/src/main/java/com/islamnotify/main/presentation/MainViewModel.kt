package com.islamnotify.main.presentation

import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.calendar.domain.CalendarRepository
import com.islamnotify.calendar.domain.DateConfig
import com.islamnotify.common.AppUtils
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.events.domain.EventsWork
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.main.domain.MainPreferencesConfig
import com.islamnotify.main.domain.MainPreferencesRepository
import com.islamnotify.main.domain.PermissionDialogs
import com.islamnotify.notification.domain.NotificationWorkState
import com.islamnotify.notification.domain.NotificationFailureCauses
import com.islamnotify.notification.domain.NotificationWork
import com.islamnotify.notification.domain.NotificationWorkResult
import com.islamnotify.prayer_times.domain.LocationPrayerResult
import com.islamnotify.prayer_times.domain.PrayerDataUseCase
import com.islamnotify.prayer_times.domain.model.CountDownDataModel
import com.islamnotify.prayer_times.domain.model.NextPrayerData
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.sounds.domain.SoundStates
import com.islamnotify.sounds.domain.SoundsConfig
import com.islamnotify.sounds.domain.SoundsWork
import com.islamnotify.sounds.utils.SoundsUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val prayerDataUseCase: PrayerDataUseCase,
    private val notificationWork: NotificationWork,
    private val mainPreferencesRepository: MainPreferencesRepository,
    eventsWork: EventsWork,
    val soundsWork: SoundsWork,
    val calendarRepository: CalendarRepository,
    private val crashReporter: CrashReporter
) : ViewModel() {


    private val _uiState = MutableStateFlow<LocationPrayerState>(LocationPrayerState.Loading)
    val uiState: StateFlow<LocationPrayerState> = _uiState

    private val _notificationState =
        MutableStateFlow<NotificationWorkState>(NotificationWorkState.Loading)
    val notificationState: StateFlow<NotificationWorkState> = _notificationState


    //    private val _preferencesState = MutableStateFlow(MainPreferencesConfig())
    val preferencesConfig: StateFlow<MainPreferencesConfig?> =
        mainPreferencesRepository.getConfig().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )


    private val _notificationFailures = MutableStateFlow<List<NotificationFailureCauses>?>(null)
    val notificationFailures: StateFlow<List<NotificationFailureCauses>?> = _notificationFailures


    private val _countDown = MutableStateFlow(CountDownDataModel(0,0,0))
    val countDown: StateFlow<CountDownDataModel> = _countDown.asStateFlow()

    private val _nextPrayer = MutableStateFlow(NextPrayerData())
    val nextPrayer: StateFlow<NextPrayerData> = _nextPrayer.asStateFlow()

    private var countDownJob: Job? = null

    private val _hijriDate = MutableStateFlow(String())
    val hijriDate = _hijriDate.asStateFlow()


    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing = _isRefreshing.asStateFlow()

    val soundsConfigState: StateFlow<SoundsConfig?> = soundsWork.getSoundsConfig()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )


    val isPermanentNotificationEnabled: StateFlow<Boolean> = notificationWork.isEnabled()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true // Default value
        )


    val prayerSoundStates: StateFlow<Map<PrayerTypes, SoundStates?>?> = soundsConfigState
        .map { config ->
            mapOf(
                PrayerTypes.FAJR to config?.fajrSoundState,
                PrayerTypes.SUNRISE to config?.sunriseSoundState,
                PrayerTypes.ZUHR to config?.zuhrSoundState,
                PrayerTypes.ASR to config?.asrSoundState,
                PrayerTypes.SUNSET to config?.sunsetSoundState,
                PrayerTypes.ISHA to config?.ishaSoundState,
                PrayerTypes.LAST_THIRD to config?.lastThirdSoundState
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )


    init {
        populateData()
        observeNextPrayerChanges()

        viewModelScope.launch(Dispatchers.IO) {
            val hijriData = calendarRepository.getHijriDate()
            _hijriDate.value =
                "${hijriData.dayOfWeek}, ${hijriData.formatedDayOfMonth} ${hijriData.monthName} ${hijriData.formatedYear}"

            if (notificationWork.isEnabled().first()) {
                startNotificationWork()
            }


            val soundsConfig = soundsWork.getSoundsConfig().first()
            if (SoundsUtils.shouldStartSoundWork(soundsConfig)) {
                soundsWork.startScheduling()
            }


            val eventConfig = eventsWork.getEventFlags().first()
            if (eventConfig.isAllEnabled && EventsUtils.areAnySubEventsEnabled(eventConfig)) {
                eventsWork.startWork()
            }

        }
    }

    fun toggleNotificationState(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                notificationWork.startWork()
            } else {
                notificationWork.cancel()
            }
        }
    }

    fun refreshData() {

        viewModelScope.launch {
            _isRefreshing.value = true

            fetchPrayerData()

            val hijriData = calendarRepository.getHijriDate()
            _hijriDate.value =
                "${hijriData.dayOfWeek}, ${hijriData.formatedDayOfMonth} ${hijriData.monthName} ${hijriData.formatedYear}"

            // Only reschedule when notifications are already on; startNotificationWork()
            // would otherwise re-enable the (disabled) notification toggle.
            if (notificationWork.isEnabled().first()) {
                startNotificationWork()
            }

            delay(700)
            _isRefreshing.value = false
        }
    }

    private val _soundMessage = MutableStateFlow<SoundMessage?>(null)
    /** The message under the list after a sound-button tap; see [SoundChangeMessage]. */
    val soundMessage: StateFlow<SoundMessage?> = _soundMessage.asStateFlow()
    private var soundMessageId = 0L

    /** Saves the next sound state at once (the icon follows the saved state) and says what it is. */
    fun togglePrayerSoundState(prayerType: PrayerTypes) {
        viewModelScope.launch {
            val saved = soundsWork.toggleSoundState(prayerType) ?: return@launch
            _soundMessage.value = SoundMessage.Changed(prayerType, saved, ++soundMessageId)
        }
    }

    /** A tap on a greyed sound button: Azan sounds are switched off in Settings. */
    fun onAzanOffSoundTap() {
        _soundMessage.value = SoundMessage.AzanOff(++soundMessageId)
    }

    /** Hides the message, unless a newer tap replaced message [id] (null: hide any). */
    fun clearSoundMessage(id: Long? = null) {
        _soundMessage.update { current -> if (id == null || current?.id == id) null else current }
    }

    fun startNotificationWork() {
        viewModelScope.launch {
            when (val result = notificationWork.startWork()) {
                is NotificationWorkResult.Success -> {
                    _notificationState.value = NotificationWorkState.Success
                    _notificationFailures.value = result.failures
                }

                is NotificationWorkResult.LocationError -> {
                    _notificationState.value = NotificationWorkState.LocationError
                    _notificationFailures.value = result.failures
                }

                is NotificationWorkResult.PrayerError -> {
                    _notificationState.value = NotificationWorkState.PrayerError
                    _notificationFailures.value = result.failures
                }

//                is NotificationWorkResult.Failed -> {
//                    _notificationState.value = NotificationWorkState.Failed
//                    _notificationFailures.value = result.failures
//                }

                is NotificationWorkResult.Error -> {
                    crashReporter.log("MainViewModel.startNotificationWork: Error state (failures=${result.failures})")
                    _notificationState.value = NotificationWorkState.Error
                    _notificationFailures.value = result.failures
                }
            }
        }
    }

    private fun populateData() {
        viewModelScope.launch {
            loadInitialData()
            Log.d("FetchPrayerTimes", "called from refreshData()")
            fetchPrayerData()
        }
    }


    private fun observeNextPrayerChanges() {
        viewModelScope.launch {
            _nextPrayer.collectLatest { nextPrayerData ->
                if (nextPrayerData.millis > 0) {
                    startCountDown(nextPrayerData.millis)
                }
            }
        }
    }


    fun startCountDown(nextPrayerMillis: Long) {
        countDownJob?.cancel()
        // Emits numbers only: the header formats them in the language shown at the time.
        countDownJob = viewModelScope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                val difference = nextPrayerMillis - now

                if (difference > 0) {
                    val seconds = TimeUnit.MILLISECONDS.toSeconds(difference) % 60
                    val minutes = TimeUnit.MILLISECONDS.toMinutes(difference) % 60
                    val hours = TimeUnit.MILLISECONDS.toHours(difference)

//                    _countDown.value = String.format(
//                        Locale.getDefault(),
//                        "%02d:%02d:%02d",
//                        hours,
//                        minutes,
//                        seconds
//                    )
                    _countDown.value = CountDownDataModel(hours.toInt(), minutes.toInt(), seconds.toInt())

                    delay(1000)

                } else {
                    _countDown.value = CountDownDataModel(0,0,0)
                    populateData()
                    break
                }
            }
        }
    }

    private suspend fun fetchPrayerData() {
        when (val result = prayerDataUseCase.getPrayerDataWithCurrentLocation()) {
            is LocationPrayerResult.PrayerError -> {
                crashReporter.log("MainViewModel.fetchPrayerData: PrayerError state shown to user")
                _uiState.value = LocationPrayerState.PrayerError
            }

            is LocationPrayerResult.LocationError -> {
                crashReporter.log("MainViewModel.fetchPrayerData: LocationError (${result.failureCause}) shown to user")
                _uiState.value = LocationPrayerState.LocationError(result.failureCause)
            }

            is LocationPrayerResult.LocationStale -> {
                _uiState.value = LocationPrayerState.LocationStale(
                    prayerData = result.prayerData,
                    locationData = result.locationData,
                    failureCause = result.failureCause
                )
                _nextPrayer.value = prayerDataUseCase.getNextPrayer(result.prayerData)
            }

            is LocationPrayerResult.Success -> {
                _uiState.value = LocationPrayerState.Success(
                    prayerData = result.prayerData,
                    locationData = result.locationData
                )
                _nextPrayer.value = prayerDataUseCase.getNextPrayer(result.prayerData)
            }
        }
    }


    fun initialTheme(): MainPreferencesConfig {
        return runBlocking {
            mainPreferencesRepository.getConfig().first()
        }
    }

    fun loadInitialData() {
        runBlocking {
            val result = prayerDataUseCase.loadInitialData()

            if (result.prayerData != null) {
                _uiState.value = LocationPrayerState.Initial(
                    prayerData = result.prayerData!!,
                    locationData = result.locationData
                )
                _nextPrayer.value = prayerDataUseCase.getNextPrayer(result.prayerData!!)
            } else {
                _uiState.value = LocationPrayerState.Loading
            }
        }

    }
}