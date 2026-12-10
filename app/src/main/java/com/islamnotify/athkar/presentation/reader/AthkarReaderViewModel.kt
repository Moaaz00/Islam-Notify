package com.islamnotify.athkar.presentation.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.islamnotify.athkar.data.AthkarDataStore
import com.islamnotify.athkar.data.AthkarNotifications
import com.islamnotify.athkar.domain.AthkarDay
import com.islamnotify.athkar.domain.AthkarRepository
import com.islamnotify.athkar.domain.AthkarSession
import com.islamnotify.athkar.domain.AthkarSessionSource
import com.islamnotify.athkar.domain.Counting
import com.islamnotify.athkar.domain.model.AthkarList
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.AthkarSettings
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.presentation.sessionTicker
import com.islamnotify.common.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

data class ReaderUiState(
    val loaded: Boolean = false,
    val list: AthkarList? = null,
    val nameAr: String = "",
    val nameEn: String = "",
    /** Set only for the after-prayer list. */
    val prayer: AthkarPrayer? = null,
    val prayersDone: Set<AthkarPrayer> = emptySet(),
    /** The items to read now (for the after-prayer list: those that apply to [prayer]). */
    val items: List<ListItem> = emptyList(),
    val counts: Map<Long, Int> = emptyMap(),
    val settings: AthkarSettings = AthkarSettings(),
    /** Page to open on: the first unfinished dhikr, or the finish page when all are done. */
    val initialPage: Int = 0
) {
    fun count(item: ListItem): Int = counts[item.id] ?: 0
    val doneCount: Int get() = items.count { Counting.state(it, count(it)).isDone }
    val isComplete: Boolean get() = items.isNotEmpty() && doneCount == items.size
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AthkarReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: AthkarRepository,
    private val sessionSource: AthkarSessionSource,
    private val dataStore: AthkarDataStore,
    private val notifications: AthkarNotifications
) : ViewModel() {

    private val listId: Long = savedStateHandle.toRoute<Screen.AthkarList>().listId

    private val session = MutableStateFlow<AthkarSession?>(null)
    private val selectedPrayer = MutableStateFlow<AthkarPrayer?>(null)

    /** True once the user picked a prayer chip; until then the list follows the current prayer. */
    private var userPickedPrayer = false

    /**
     * Counts shown on screen. Taps update this immediately and are written in order behind it, so
     * fast tapping never loses a count to a database round-trip. A database change (e.g. a reset
     * from the edit screen) is applied by reading the counts again while holding [writeLock], and
     * only if no tap happened meanwhile: a Room emission itself may have been read before a later
     * write committed, so its values are never applied directly.
     */
    private val counts = MutableStateFlow(CountsSnapshot(key = null, counts = emptyMap()))
    private val pendingWrites = AtomicInteger(0)
    private val writeLock = Mutex()
    private val hintSaved = AtomicBoolean(false)

    /** Observed, so a rename from the edit screen shows here too. */
    private val list: StateFlow<AthkarList?> = repository.observeLists()
        .map { lists -> lists.firstOrNull { it.id == listId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** False until an occasion list's old counts are cleared, so they never show for a moment. */
    private val ready = MutableStateFlow(false)

    private val sessionKey = combine(
        session.filterNotNull(), selectedPrayer, list.filterNotNull(), ready.filter { it }
    ) { s, prayer, l, _ ->
        AthkarDay.sessionKey(s.date, if (l.isPerPrayer) prayer ?: AthkarPrayer.FAJR else null)
    }

    private val allItems = repository.observeItems(listId)

    private val initialPages = mutableMapOf<String, Int>()

    init {
        // An occasion (after eating, travel…) is said again each time: it starts from zero.
        viewModelScope.launch {
            if (repository.list(listId)?.isOccasion == true) repository.clearProgress(listId)
            ready.value = true
        }
        refreshSession()
        // A reader left open across Fajr moves to the new athkar day by itself.
        viewModelScope.launch {
            sessionTicker(sessionSource).collect { now ->
                if (session.value?.date != now.date) applySession(now) else session.value = now
            }
        }
        viewModelScope.launch {
            sessionKey.flatMapLatest { key -> repository.observeProgress(listId, key).map { key } }
                .collect { key ->
                    writeLock.withLock {
                        // Under the lock no write is in flight, so this read sees every committed
                        // tap; a tap made during the read keeps pendingWrites above 0.
                        val fresh = repository.observeProgress(listId, key).first()
                        if (key != counts.value.key || pendingWrites.get() == 0) {
                            counts.value = CountsSnapshot(key, fresh)
                        }
                    }
                }
        }
    }

    private val dayDone = combine(session.filterNotNull(), list.filterNotNull()) { s, l -> s to l }
        .flatMapLatest { (s, l) ->
            if (!l.isPerPrayer) flowOf(emptySet())
            else combine(repository.observeDayProgress(s.date), allItems) { rows, items ->
                AthkarPrayer.entries.filter { prayer ->
                    val key = AthkarDay.sessionKey(s.date, prayer)
                    val c = rows.filter { it.listId == listId && it.sessionKey == key }.associate { it.itemId to it.count }
                    val due = items.filter { it.appliesTo(prayer) }
                    due.isNotEmpty() && due.all { Counting.state(it, c[it.id] ?: 0).isDone }
                }.toSet()
            }
        }

    val state: StateFlow<ReaderUiState> = combine(
        combine(list, session, selectedPrayer) { l, s, p -> Triple(l, s, p) },
        allItems,
        counts,
        dataStore.settings,
        dayDone
    ) { (l, s, p), items, snapshot, settings, done ->
        if (l == null || s == null) return@combine ReaderUiState(settings = settings)
        val content = repository.content()
        val builtIn = l.builtInKey?.let { content.list(it) }
        val prayer = if (l.isPerPrayer) p ?: AthkarPrayer.FAJR else null
        val visible = items.filter { it.appliesTo(prayer) }
        val key = AthkarDay.sessionKey(s.date, prayer)
        // Counts belong to the session they were loaded for; until the new session's counts
        // arrive, show none rather than the previous prayer's.
        val loaded = snapshot.key == key
        val shownCounts = if (loaded) snapshot.counts else emptyMap()
        val initial = if (!loaded) 0 else initialPages.getOrPut(key) {
            visible.indexOfFirst { !Counting.state(it, shownCounts[it.id] ?: 0).isDone }
                .takeIf { it >= 0 } ?: visible.size
        }
        ReaderUiState(
            loaded = loaded,
            list = l,
            nameAr = builtIn?.nameAr ?: l.customName.orEmpty(),
            nameEn = builtIn?.nameEn ?: l.customName.orEmpty(),
            prayer = prayer,
            prayersDone = done,
            items = visible,
            counts = shownCounts,
            settings = settings,
            initialPage = initial.coerceAtMost(visible.size)
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderUiState())

    init {
        // A finished morning/evening list no longer needs its reminder in the shade.
        viewModelScope.launch {
            state.filter { it.isComplete }.collect { done ->
                ReminderKind.entries.firstOrNull { it.listKey == done.list?.builtInKey }?.let(notifications::cancel)
            }
        }
    }

    /** Re-reads the athkar day and prayer (on open and on return to the screen). */
    fun refreshSession() {
        viewModelScope.launch { applySession(sessionSource.current(ZonedDateTime.now())) }
    }

    /** A new day forgets the picked chip; otherwise the list follows the current prayer. */
    private fun applySession(now: AthkarSession) {
        if (session.value?.date != now.date) userPickedPrayer = false
        session.value = now
        if (!userPickedPrayer || selectedPrayer.value == null) {
            selectedPrayer.value = now.currentPrayer ?: AthkarPrayer.FAJR
        }
    }

    fun selectPrayer(prayer: AthkarPrayer) {
        userPickedPrayer = true
        selectedPrayer.value = prayer
    }

    /**
     * Counts one tap on [item]. Returns what the tap meant, or null when the dhikr was already
     * complete (a tap during the short pause before moving on must not count anywhere).
     */
    fun tap(item: ListItem): Counting.TapResult? {
        val snapshot = counts.value
        val key = snapshot.key ?: return null
        if (!state.value.settings.hintSeen && hintSaved.compareAndSet(false, true)) {
            viewModelScope.launch { dataStore.setHintSeen() }
        }
        val before = snapshot.counts[item.id] ?: 0
        if (before >= item.target) return null
        val after = before + 1
        counts.update { it.copy(counts = it.counts + (item.id to after)) }
        write(item.id, key, after)
        return Counting.tapResult(item, before, after)
    }

    fun reset(item: ListItem) {
        val key = counts.value.key ?: return
        counts.update { it.copy(counts = it.counts - item.id) }
        write(item.id, key, 0)
    }

    fun setTextScale(scale: Float) {
        viewModelScope.launch { dataStore.setTextScale(scale) }
    }

    private fun write(itemId: Long, key: String, count: Int) {
        pendingWrites.incrementAndGet()
        viewModelScope.launch {
            try {
                writeLock.withLock { repository.setCount(listId, itemId, key, count) }
            } finally {
                pendingWrites.decrementAndGet()
            }
        }
    }
}

/** Counts together with the session they belong to, so a session switch always emits. */
private data class CountsSnapshot(val key: String?, val counts: Map<Long, Int>)
