package com.islamnotify.main.presentation

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.batoulapps.adhan2.CalculationMethod
import com.islamnotify.R
import com.islamnotify.calendar.domain.CalendarRepository
import com.islamnotify.calendar.domain.DateConfig
import com.islamnotify.common.AppUtils
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.common.data.LocationIdentity
import com.islamnotify.common.data.PrayerInputsReader
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.events.domain.EventsWork
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.location.domain.LocationRepository
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.main.domain.MainPreferencesConfig
import com.islamnotify.main.domain.MainPreferencesRepository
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
import com.islamnotify.warnings.domain.StatusMonitor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val locationRepository: LocationRepository,
    private val statusMonitor: StatusMonitor,
    private val prayerDataUseCase: PrayerDataUseCase,
    private val prayerInputsReader: PrayerInputsReader,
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

    /** The running load of prayer times: the one at start, or a retry. */
    private var loadJob: Job? = null

    private val _hijriDate = MutableStateFlow(String())
    val hijriDate = _hijriDate.asStateFlow()

    /** The civil day [hijriDate] was built for; null until it is built. */
    @Volatile
    private var hijriDateDay: LocalDate? = null

    private val languageChangeTracker = LanguageChangeTracker()

    /**
     * The saved place, for the location chip. Read once up front, like the cached prayer times in
     * [loadInitialData], so the chip doesn't appear a frame late.
     */
    val savedLocation: StateFlow<SavedLocation?> = locationRepository.observeSavedLocation()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = runBlocking { locationRepository.observeSavedLocation().first() }
        )

    /** True while a position is being found (for "Locating…" before any place is saved). */
    val isLocating: StateFlow<Boolean> = locationRepository.isLocating

    /** True while automatic mode hasn't been able to update the place lately ("· not updated"). */
    val isLocationNotUpdated: StateFlow<Boolean> = statusMonitor.locationNotUpdating
        .map { it != null }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )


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
        reloadWhenPlaceChanges()
        reloadWhenPrayerSettingsChange()
        refreshWhenHijriOffsetChanges()

        viewModelScope.launch(Dispatchers.IO) {
            refreshHijriDate()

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
                notificationWork.startWork(enable = true)
            } else {
                notificationWork.cancel()
            }
        }
    }

    fun refreshData() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            val startedAt = SystemClock.elapsedRealtime()
            try {
                fetchPrayerData()
                refreshHijriDate()

                // Only reschedule when notifications are already on; startNotificationWork()
                // would otherwise re-enable the (disabled) notification toggle.
                if (notificationWork.isEnabled().first()) {
                    startNotificationWork()
                }
            } finally {
                try {
                    // Keep the pull-to-refresh indicator visible for at least 1 s so fast cached
                    // refreshes give clear feedback that a refresh actually happened.
                    val remaining = MIN_REFRESH_INDICATOR_MS - (SystemClock.elapsedRealtime() - startedAt)
                    if (remaining > 0L) delay(remaining)
                } finally {
                    _isRefreshing.value = false
                }
            }
        }
    }

    /**
     * Called each time the home screen is shown, with the language it is shown in. This view model
     * outlives the activity being recreated for a new app language, so on a change the Hijri date
     * line and the notification (which the system keeps showing as last drawn) are rebuilt in it.
     */
    fun onLanguageShown(languageTag: String) {
        if (!languageChangeTracker.onShown(languageTag)) return
        viewModelScope.launch {
            refreshHijriDate()
            // Only when notifications are on; startNotificationWork() would turn them on.
            if (notificationWork.isEnabled().first()) {
                startNotificationWork()
            }
        }
    }

    /**
     * Keeps the Hijri date line current while the home screen is shown: rebuilds it at once (the
     * day or the Hijri adjustment in Settings may have changed while the screen was away), then
     * again when the day changes, checked at midnight and at least once a minute (see
     * [DayChangeCheck]). Runs until cancelled.
     */
    suspend fun keepHijriDateCurrent() {
        refreshHijriDate()
        while (true) {
            delay(DayChangeCheck.millisUntilNextCheck(ZonedDateTime.now()))
            if (hijriDateDay != LocalDate.now()) {
                refreshHijriDate()
            }
        }
    }

    /**
     * Looks for a position and prayer times again, from the header shown while there are none.
     * The header shows "Finding your location…" meanwhile. Ignored while a load is running.
     */
    fun retry() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            _uiState.value = LocationPrayerState.Loading
            fetchPrayerData()
            // Only when notifications are on; startNotificationWork() would turn them on.
            if (notificationWork.isEnabled().first()) {
                startNotificationWork()
            }
        }
    }

    /**
     * Called when the home screen comes back. While it shows that there are no times, tries again
     * if that could help now (see [HomeHeaderStates.retryOnResume]).
     */
    fun onScreenResumed() {
        statusMonitor.refresh()
        if (HomeHeaderStates.retryOnResume(_uiState.value, locationRepository.accessProblem())) {
            retry()
        }
    }

    /**
     * Loads prayer times again when the saved place changes (see [PlaceChange]): a city chosen in
     * city search, a position found by "Use my location", a move saved by the background work.
     * Without times the header shows "Finding" meanwhile; otherwise the old times stay until the
     * new ones are ready.
     */
    private fun reloadWhenPlaceChanges() {
        viewModelScope.launch {
            var previous = savedLocation.value?.let(LocationIdentity::of)
            var previousCountryCode = savedLocation.value?.countryCode
            savedLocation.collect { saved ->
                val current = saved?.let(LocationIdentity::of)
                val currentCountryCode = saved?.countryCode
                if (PlaceChange.needsReload(
                        previous = previous,
                        current = current,
                        loadRunning = loadJob?.isActive == true,
                        previousCountryCode = previousCountryCode,
                        currentCountryCode = currentCountryCode
                    )
                ) {
                    // A load still running was for the old place: its result must not win.
                    loadJob?.cancel()
                    if (HomeHeaderStates.hasTimes(_uiState.value)) {
                        loadJob = viewModelScope.launch { fetchPrayerData() }
                    } else {
                        retry()
                    }
                }
                previous = current
                previousCountryCode = currentCountryCode
            }
        }
    }

    /**
     * Recomputes prayer times and next-prayer selection live when calculation method, minute
     * offsets, DST, or next-prayer visibility flags change in Settings. Ignores the initial
     * emission (handled by [populateData]) and ignores cached-time writes via distinctUntilChanged.
     */
    private fun reloadWhenPrayerSettingsChange() {
        viewModelScope.launch {
            prayerInputsReader.changes()
                .map { it?.config?.copy(autoCalculationMethod = null) }
                .distinctUntilChanged()
                .drop(1)
                .collect { config ->
                    if (config == null) return@collect
                    loadJob?.cancel()
                    loadJob = viewModelScope.launch { fetchPrayerData() }
                }
        }
    }

    /** Rebuilds the Home Hijri date line immediately when the Hijri offset changes in Settings. */
    private fun refreshWhenHijriOffsetChanges() {
        viewModelScope.launch {
            calendarRepository.observeConfig()
                .map { it.hijriOffset }
                .distinctUntilChanged()
                .drop(1)
                .collect { refreshHijriDate() }
        }
    }

    /** Builds the Hijri date line for today, in the app's language. */
    private suspend fun refreshHijriDate() {
        val today = LocalDate.now()
        val hijriData = calendarRepository.getHijriDate()
        _hijriDate.value = context.getLocalizedContext().getString(
            R.string.home_hijri_date_line,
            hijriData.dayOfWeek,
            hijriData.formatedDayOfMonth,
            hijriData.monthName,
            hijriData.formatedYear
        )
        hijriDateDay = today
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
        loadJob = viewModelScope.launch {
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

    private companion object {
        const val MIN_REFRESH_INDICATOR_MS = 1_000L
    }
}