package com.islamnotify.athkar.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.athkar.data.AthkarDataStore
import com.islamnotify.athkar.domain.AthkarDay
import com.islamnotify.athkar.domain.AthkarRepository
import com.islamnotify.athkar.domain.AthkarSession
import com.islamnotify.athkar.domain.AthkarSessionSource
import com.islamnotify.athkar.domain.Counting
import com.islamnotify.athkar.domain.model.AthkarList
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.ReminderKind
import com.islamnotify.athkar.domain.model.ReminderSetting
import com.islamnotify.athkar.presentation.sessionTicker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import javax.inject.Inject

data class HomeListUi(
    val list: AthkarList,
    val nameAr: String,
    val nameEn: String,
    /** Items (or, for the after-prayer list, prayers) in total and done. */
    val total: Int,
    val done: Int,
    val itemCount: Int,
    val isPerPrayer: Boolean,
    /** Set for the morning/evening lists. */
    val reminderKind: ReminderKind?,
    val reminder: ReminderSetting?
) {
    val isComplete: Boolean get() = total > 0 && done >= total
}

data class HomeUiState(
    /** False without a saved location: after-prayer reminders then use their fixed time. */
    val hasPrayerTimes: Boolean = true,
    val builtIn: List<HomeListUi> = emptyList(),
    val custom: List<HomeListUi> = emptyList(),
    /** The content has occasion lists: show the «أذكار أخرى» card. */
    val hasOccasions: Boolean = false,
    val loaded: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AthkarHomeViewModel @Inject constructor(
    private val repository: AthkarRepository,
    private val sessionSource: AthkarSessionSource,
    dataStore: AthkarDataStore
) : ViewModel() {

    private val session: Flow<AthkarSession> = sessionTicker(sessionSource)
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    init {
        viewModelScope.launch {
            repository.pruneProgress(sessionSource.current(ZonedDateTime.now()).date.minusDays(KEEP_DAYS))
        }
    }

    private val listsWithItems: Flow<List<Pair<AthkarList, List<ListItem>>>> =
        // Occasion lists live behind the «أذكار أخرى» card, not on the tab.
        repository.observeLists().map { lists -> lists.filterNot { it.isOccasion } }.flatMapLatest { lists ->
            if (lists.isEmpty()) flowOf(emptyList())
            else combine(lists.map { list -> repository.observeItems(list.id).map { list to it } }) { it.toList() }
        }

    val state: StateFlow<HomeUiState> = combine(
        listsWithItems,
        session.distinctUntilChangedBy { it.date },
        session.flatMapLatest { repository.observeDayProgress(it.date) },
        dataStore.settings
    ) { lists, session, progress, settings ->
        val content = repository.content()
        val byKey = progress.groupBy { it.sessionKey }
        val rows = lists.map { (list, items) ->
            val builtIn = list.builtInKey?.let { content.list(it) }
            val kind = ReminderKind.entries.firstOrNull { it.listKey == list.builtInKey }
            val (total, done) = if (list.isPerPrayer) {
                val prayersDone = AthkarPrayer.entries.count { prayer ->
                    val counts = byKey[AthkarDay.sessionKey(session.date, prayer)].orEmpty()
                        .filter { it.listId == list.id }.associate { it.itemId to it.count }
                    val due = items.filter { it.appliesTo(prayer) }
                    due.isNotEmpty() && due.all { Counting.state(it, counts[it.id] ?: 0).isDone }
                }
                AthkarPrayer.entries.size to prayersDone
            } else {
                val counts = byKey[AthkarDay.sessionKey(session.date, null)].orEmpty()
                    .filter { it.listId == list.id }.associate { it.itemId to it.count }
                items.size to items.count { Counting.state(it, counts[it.id] ?: 0).isDone }
            }
            HomeListUi(
                list = list,
                nameAr = builtIn?.nameAr ?: list.customName.orEmpty(),
                nameEn = builtIn?.nameEn ?: list.customName.orEmpty(),
                total = total,
                done = done,
                itemCount = items.size,
                isPerPrayer = list.isPerPrayer,
                reminderKind = kind,
                reminder = kind?.let(settings::reminder)
            )
        }
        HomeUiState(
            hasPrayerTimes = session.prayerTimes != null,
            builtIn = rows.filter { it.list.isBuiltIn },
            custom = rows.filterNot { it.list.isBuiltIn },
            hasOccasions = content.occasionGroups.isNotEmpty(),
            loaded = true
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun createList(name: String, onCreated: (Long) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { onCreated(repository.createList(trimmed)) }
    }

    private companion object {
        /** Progress older than this many athkar days is deleted. */
        const val KEEP_DAYS = 2L
    }
}
