package com.islamnotify.athkar.presentation.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.islamnotify.athkar.domain.AthkarRepository
import com.islamnotify.athkar.domain.AthkarSessionSource
import com.islamnotify.athkar.domain.CustomDhikrDraft
import com.islamnotify.athkar.domain.model.translationOf
import com.islamnotify.athkar.domain.model.AthkarList
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.ListKind
import com.islamnotify.athkar.domain.model.Moment
import com.islamnotify.common.Screen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import javax.inject.Inject

/** A built-in dhikr that can be added from the "existing dhikr" tab. */
data class CatalogEntry(
    val sourceListKey: String,
    val listNameAr: String,
    val listNameEn: String,
    val dhikrId: String,
    val text: String,
    val translation: String?,
    val count: Int,
    /** Text and translation without diacritics, for search. */
    val searchText: String,
    /** When to say it, if its note says so (e.g. «عند الرجوع من السفر»). */
    val moment: Moment? = null
)

data class EditUiState(
    val loaded: Boolean = false,
    val list: AthkarList? = null,
    val nameAr: String = "",
    val nameEn: String = "",
    val items: List<ListItem> = emptyList(),
    val catalog: List<CatalogEntry> = emptyList(),
    /** True once the list was deleted: the screen closes. */
    val deleted: Boolean = false
)

@HiltViewModel
class AthkarEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: AthkarRepository,
    private val sessionSource: AthkarSessionSource
) : ViewModel() {

    private val listId: Long = savedStateHandle.toRoute<Screen.AthkarEdit>().listId
    private val list = MutableStateFlow<AthkarList?>(null)
    private val deleted = MutableStateFlow(false)
    private val catalog = MutableStateFlow<List<CatalogEntry>>(emptyList())

    init {
        viewModelScope.launch {
            list.value = repository.list(listId)
            val content = repository.content()
            catalog.value = content.lists.flatMap { builtIn ->
                builtIn.items.mapNotNull { item ->
                    val dhikr = content.athkar[item.dhikrId] ?: return@mapNotNull null
                    val text = item.text ?: dhikr.text
                    val translation = translationOf(item, dhikr)
                    CatalogEntry(
                        sourceListKey = builtIn.key,
                        listNameAr = builtIn.nameAr,
                        listNameEn = builtIn.nameEn,
                        dhikrId = item.dhikrId,
                        text = text,
                        translation = translation,
                        count = item.count,
                        // An occasion's title is searchable too: «السفر» finds the travel duas.
                        searchText = normalizeForSearch(
                            listOfNotNull(
                                text, translation, item.occasion?.ar, item.occasion?.en,
                                builtIn.nameAr.takeIf { builtIn.kind == ListKind.OCCASION },
                                builtIn.nameEn.takeIf { builtIn.kind == ListKind.OCCASION },
                                builtIn.group?.nameAr, builtIn.group?.nameEn
                            ).joinToString(" ")
                        ),
                        moment = item.occasion
                    )
                }
            }
        }
    }

    val state: StateFlow<EditUiState> = combine(
        list, repository.observeItems(listId), catalog, deleted
    ) { l, items, entries, isDeleted ->
        if (l == null) return@combine EditUiState(deleted = isDeleted)
        val builtIn = l.builtInKey?.let { repository.content().list(it) }
        EditUiState(
            loaded = true,
            list = l,
            nameAr = builtIn?.nameAr ?: l.customName.orEmpty(),
            nameEn = builtIn?.nameEn ?: l.customName.orEmpty(),
            items = items,
            catalog = entries,
            deleted = isDeleted
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EditUiState())

    fun saveOrder(order: List<Pair<Long, String?>>) = launch { repository.saveOrder(listId, order) }

    fun setTarget(item: ListItem, target: Int) = launch { repository.setTarget(item.id, target) }

    fun stepTarget(item: ListItem, delta: Int) = launch { repository.changeTarget(item.id, delta) }

    fun delete(item: ListItem) = launch { repository.deleteItem(item.id) }

    fun undoDelete(item: ListItem) = launch { repository.undoDelete(item.id) }

    fun addExisting(entry: CatalogEntry, sectionKey: String?) =
        launch { repository.addBuiltIn(listId, entry.sourceListKey, entry.dhikrId, sectionKey) }

    fun addCustom(draft: CustomDhikrDraft) = launch { repository.addCustom(listId, draft) }

    fun updateCustom(item: ListItem, draft: CustomDhikrDraft) = launch { repository.updateCustom(item.id, draft) }

    fun resetToday() = launch {
        repository.resetDay(listId, sessionSource.current(ZonedDateTime.now()).date)
    }

    fun restoreDefault() = launch { repository.restoreDefault(listId) }

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        launch {
            repository.renameList(listId, trimmed)
            list.value = repository.list(listId)
        }
    }

    fun deleteList() = launch {
        repository.deleteList(listId)
        deleted.value = true
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        private val DIACRITICS = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]")

        /** Ignores tashkeel, tatweel and the common alef/yaa/taa-marbuta spellings when searching. */
        fun normalizeForSearch(text: String): String = DIACRITICS.replace(text, "")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
            .replace('ى', 'ي').replace('ة', 'ه')
            .lowercase()
    }
}
