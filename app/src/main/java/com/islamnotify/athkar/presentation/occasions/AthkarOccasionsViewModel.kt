package com.islamnotify.athkar.presentation.occasions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.islamnotify.athkar.domain.AthkarRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** One row of the «أذكار أخرى» screen: an occasion list, opened in the reader by [listId]. */
data class OccasionRow(
    val listId: Long,
    val nameAr: String,
    val nameEn: String,
    val itemCount: Int
)

/** A chapter of the screen (e.g. «أذكار الطعام») with its occasions, in the notes' order. */
data class OccasionGroupUi(
    val key: String,
    val nameAr: String,
    val nameEn: String,
    val rows: List<OccasionRow>
)

data class OccasionsUiState(
    val groups: List<OccasionGroupUi> = emptyList(),
    val loaded: Boolean = false
)

@HiltViewModel
class AthkarOccasionsViewModel @Inject constructor(
    private val repository: AthkarRepository
) : ViewModel() {

    val state: StateFlow<OccasionsUiState> = repository.observeLists().map { lists ->
        val content = repository.content()
        val idByKey = lists.filter { it.isOccasion }.associate { it.builtInKey to it.id }
        OccasionsUiState(
            groups = content.occasionGroups.mapNotNull { (group, occasions) ->
                val rows = occasions.mapNotNull { occasion ->
                    val id = idByKey[occasion.key] ?: return@mapNotNull null
                    OccasionRow(id, occasion.nameAr, occasion.nameEn, occasion.items.size)
                }
                rows.takeIf { it.isNotEmpty() }?.let { OccasionGroupUi(group.key, group.nameAr, group.nameEn, it) }
            },
            loaded = true
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OccasionsUiState())
}
