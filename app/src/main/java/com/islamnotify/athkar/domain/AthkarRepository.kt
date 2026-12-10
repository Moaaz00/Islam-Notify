package com.islamnotify.athkar.domain

import com.islamnotify.athkar.domain.model.AthkarContent
import com.islamnotify.athkar.domain.model.AthkarList
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.ListItem
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.ZonedDateTime

/** Lists, their items (built-in content merged with the user's edits) and counting progress. */
interface AthkarRepository {

    suspend fun content(): AthkarContent

    /** All lists in display order. Built-in lists are copied in on first use. */
    fun observeLists(): Flow<List<AthkarList>>

    suspend fun list(listId: Long): AthkarList?

    /** The list's items in reading order. */
    fun observeItems(listId: Long): Flow<List<ListItem>>

    /** itemId → count for one session of one list. */
    fun observeProgress(listId: Long, sessionKey: String): Flow<Map<Long, Int>>

    /** Every progress row of the athkar day [date], across all lists and prayers. */
    fun observeDayProgress(date: LocalDate): Flow<List<ProgressEntry>>

    suspend fun setCount(listId: Long, itemId: Long, sessionKey: String, count: Int)

    /** Clears one session of one list (for the after-prayer list: the current prayer only). */
    suspend fun resetSession(listId: Long, sessionKey: String)

    /** Clears every session of one list on [date] (all five prayers for the after-prayer list). */
    suspend fun resetDay(listId: Long, date: LocalDate)

    /** Clears every count of one list (occasion lists restart each time they are opened). */
    suspend fun clearProgress(listId: Long)

    /** Deletes progress of athkar days before [keepFrom]. */
    suspend fun pruneProgress(keepFrom: LocalDate)

    // ---- editing ----

    suspend fun createList(name: String): Long
    suspend fun renameList(listId: Long, name: String)

    /** Deletes one of the user's own lists. Built-in lists cannot be deleted. */
    suspend fun deleteList(listId: Long)

    /** Rewrites the order and sections of a list from the edit screen's flattened order. */
    suspend fun saveOrder(listId: Long, order: List<Pair<Long, String?>>)

    suspend fun setTarget(itemId: Long, target: Int)

    /** Adds [delta] to the count in one SQL step, so fast stepper taps all land. */
    suspend fun changeTarget(itemId: Long, delta: Int)
    suspend fun deleteItem(itemId: Long)

    /** Puts back the item most recently removed by [deleteItem] (with its counts), if it was [itemId]. */
    suspend fun undoDelete(itemId: Long)

    /** Adds a built-in dhikr (as it appears in [sourceListKey]) to the end of [sectionKey]. */
    suspend fun addBuiltIn(listId: Long, sourceListKey: String, dhikrId: String, sectionKey: String?)

    suspend fun addCustom(listId: Long, draft: CustomDhikrDraft)
    suspend fun updateCustom(itemId: Long, draft: CustomDhikrDraft)

    /** Replaces a built-in list's items with the shipped version. */
    suspend fun restoreDefault(listId: Long)
}

data class ProgressEntry(val listId: Long, val itemId: Long, val sessionKey: String, val count: Int)

/** A dhikr the user writes. Only [text] is required; blank optional fields are stored as absent. */
data class CustomDhikrDraft(
    val text: String,
    val target: Int,
    val virtue: String?,
    val reference: String?,
    val translation: String?,
    val sectionKey: String?
)

/** Today's athkar day and, if prayer times are known, the five prayers of that day. */
data class AthkarSession(
    val date: LocalDate,
    val prayerTimes: Map<AthkarPrayer, ZonedDateTime>?,
    val currentPrayer: AthkarPrayer?
)

fun interface AthkarSessionSource {
    suspend fun current(now: ZonedDateTime): AthkarSession
}
