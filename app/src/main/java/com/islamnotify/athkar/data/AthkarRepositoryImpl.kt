package com.islamnotify.athkar.data

import android.util.Log
import androidx.room.withTransaction
import com.islamnotify.athkar.domain.AthkarRepository
import com.islamnotify.athkar.domain.CustomDhikrDraft
import com.islamnotify.athkar.domain.ProgressEntry
import com.islamnotify.athkar.domain.model.AthkarContent
import com.islamnotify.athkar.domain.model.AthkarList
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.ListKind
import com.islamnotify.common.domain.CrashReporter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AthkarRepositoryImpl @Inject constructor(
    private val database: AthkarDatabase,
    private val contentLoader: AthkarContentLoader,
    private val crashReporter: CrashReporter
) : AthkarRepository {

    private val dao = database.dao()
    private val seedMutex = Mutex()

    /** The last item removed from the edit screen, kept in memory for its Undo. */
    @Volatile private var lastDeleted: Pair<ItemEntity, List<ProgressEntity>>? = null
    @Volatile private var seeded = false

    override suspend fun content(): AthkarContent = contentLoader.get()

    /** Copies in built-in lists that aren't in the database yet (first use, or new in an update). */
    private suspend fun ensureSeeded() {
        if (seeded) return
        seedMutex.withLock {
            if (seeded) return
            val content = contentLoader.get()
            database.withTransaction {
                val existing = dao.getLists().mapNotNull { it.builtInKey }.toSet()
                var position = dao.maxListPosition()
                content.lists.filter { it.key !in existing }.forEach { builtIn ->
                    val id = dao.insertList(ListEntity(builtInKey = builtIn.key, customName = null, position = ++position))
                    dao.insertItems(ItemMerger.seedItems(id, builtIn))
                }
            }
            seeded = true
        }
    }

    override fun observeLists(): Flow<List<AthkarList>> = flow {
        ensureSeeded()
        val content = contentLoader.get()
        val known = content.lists.map { it.key }.toSet()
        emitAll(dao.observeLists().map { rows ->
            // A built-in list the content no longer ships is hidden rather than shown nameless.
            rows.filter { it.builtInKey == null || it.builtInKey in known }.map { it.toDomain(content) }
        })
    }.distinctUntilChanged()

    override suspend fun list(listId: Long): AthkarList? {
        ensureSeeded()
        return dao.getList(listId)?.toDomain(contentLoader.get())
    }

    override fun observeItems(listId: Long): Flow<List<ListItem>> = flow {
        ensureSeeded()
        val content = contentLoader.get()
        emitAll(dao.observeItems(listId).map { rows ->
            rows.mapNotNull { row ->
                ItemMerger.merge(row, content).also {
                    if (it == null) {
                        Log.w(TAG, "item ${row.id} points at missing dhikr ${row.dhikrId}")
                        crashReporter.log("Athkar: item points at missing dhikr ${row.dhikrId}")
                    }
                }
            }
        })
    }.distinctUntilChanged()

    override fun observeProgress(listId: Long, sessionKey: String): Flow<Map<Long, Int>> =
        dao.observeProgress(listId, sessionKey)
            .map { rows -> rows.associate { it.itemId to it.count } }
            .distinctUntilChanged()

    override fun observeDayProgress(date: LocalDate): Flow<List<ProgressEntry>> =
        dao.observeDayProgress(date.toString())
            .map { rows -> rows.map { ProgressEntry(it.listId, it.itemId, it.sessionKey, it.count) } }
            .distinctUntilChanged()

    override suspend fun setCount(listId: Long, itemId: Long, sessionKey: String, count: Int) {
        if (count <= 0) dao.deleteProgress(itemId, sessionKey)
        else dao.upsertProgress(ProgressEntity(itemId = itemId, sessionKey = sessionKey, listId = listId, count = count))
    }

    override suspend fun resetSession(listId: Long, sessionKey: String) =
        dao.deleteSession(listId, sessionKey)

    override suspend fun resetDay(listId: Long, date: LocalDate) {
        forgetUndo(listId)
        dao.deleteDay(listId, date.toString())
    }

    override suspend fun clearProgress(listId: Long) {
        forgetUndo(listId)
        dao.deleteProgressOfList(listId)
    }

    override suspend fun pruneProgress(keepFrom: LocalDate) =
        dao.deleteProgressBefore(keepFrom.toString())

    // ---- editing ----

    override suspend fun createList(name: String): Long {
        ensureSeeded()
        return database.withTransaction {
            dao.insertList(ListEntity(builtInKey = null, customName = name.trim(), position = dao.maxListPosition() + 1))
        }
    }

    override suspend fun renameList(listId: Long, name: String) = dao.renameList(listId, name.trim())

    override suspend fun deleteList(listId: Long) = dao.deleteCustomList(listId)

    override suspend fun saveOrder(listId: Long, order: List<Pair<Long, String?>>) {
        forgetUndo(listId)
        database.withTransaction {
            order.forEachIndexed { index, (itemId, section) ->
                dao.updatePlacement(itemId, listId, index, section)
            }
        }
    }

    override suspend fun setTarget(itemId: Long, target: Int) =
        dao.updateTarget(itemId, target.coerceIn(1, MAX_TARGET))

    override suspend fun changeTarget(itemId: Long, delta: Int) =
        dao.adjustTarget(itemId, delta, MAX_TARGET)

    /** Undo only applies right after the delete: a later change to the list makes it unsafe. */
    private fun forgetUndo(listId: Long) {
        if (lastDeleted?.first?.listId == listId) lastDeleted = null
    }

    override suspend fun deleteItem(itemId: Long) {
        database.withTransaction {
            val item = dao.getItem(itemId) ?: return@withTransaction
            lastDeleted = item to dao.getProgressOfItem(itemId)
            dao.deleteItem(itemId)
        }
    }

    override suspend fun undoDelete(itemId: Long) {
        val (item, progress) = lastDeleted?.takeIf { it.first.id == itemId } ?: return
        lastDeleted = null
        database.withTransaction {
            // The list may have been deleted (or restored to default) since.
            if (dao.getList(item.listId) == null || dao.getItem(item.id) != null) return@withTransaction
            dao.insertItem(item)
            dao.insertProgress(progress)
        }
    }

    override suspend fun addBuiltIn(listId: Long, sourceListKey: String, dhikrId: String, sectionKey: String?) {
        val builtIn = contentLoader.get().item(sourceListKey, dhikrId) ?: return
        insertAtEndOfSection(
            listId,
            ItemEntity(
                listId = listId,
                position = 0,
                sectionKey = sectionKey,
                sourceListKey = sourceListKey,
                dhikrId = dhikrId,
                customText = null,
                customVirtue = null,
                customReference = null,
                target = builtIn.count
            )
        )
    }

    override suspend fun addCustom(listId: Long, draft: CustomDhikrDraft) {
        val text = draft.text.trim()
        if (text.isEmpty()) return
        insertAtEndOfSection(
            listId,
            ItemEntity(
                listId = listId,
                position = 0,
                sectionKey = draft.sectionKey,
                sourceListKey = null,
                dhikrId = null,
                customText = text,
                customVirtue = draft.virtue.blankToNull(),
                customReference = draft.reference.blankToNull(),
                customTranslation = draft.translation.blankToNull(),
                target = draft.target.coerceIn(1, MAX_TARGET)
            )
        )
    }

    override suspend fun updateCustom(itemId: Long, draft: CustomDhikrDraft) {
        val text = draft.text.trim()
        if (text.isEmpty()) return
        database.withTransaction {
            val item = dao.getItem(itemId) ?: return@withTransaction
            dao.updateCustom(
                id = itemId,
                text = text,
                virtue = draft.virtue.blankToNull(),
                reference = draft.reference.blankToNull(),
                translation = draft.translation.blankToNull(),
                target = draft.target.coerceIn(1, MAX_TARGET)
            )
            if (draft.sectionKey != item.sectionKey) {
                val others = dao.getItems(item.listId).filter { it.id != itemId }
                val updated = item.copy(sectionKey = draft.sectionKey)
                rewritePlacement(item.listId, insertAfterSection(others, updated))
            }
        }
    }

    override suspend fun restoreDefault(listId: Long) {
        forgetUndo(listId)
        val list = dao.getList(listId) ?: return
        val builtIn = list.builtInKey?.let { contentLoader.get().list(it) } ?: return
        database.withTransaction {
            dao.deleteItemsOf(listId)
            dao.insertItems(ItemMerger.seedItems(listId, builtIn))
        }
    }

    // ---- helpers ----

    private suspend fun insertAtEndOfSection(listId: Long, item: ItemEntity) {
        database.withTransaction {
            val existing = dao.getItems(listId)
            val newId = dao.insertItem(item.copy(position = existing.size))
            rewritePlacement(listId, insertAfterSection(existing, item.copy(id = newId)))
        }
    }

    /** [items] with [item] placed after the last item of its section (or at the end). */
    private fun insertAfterSection(items: List<ItemEntity>, item: ItemEntity): List<ItemEntity> {
        val index = item.sectionKey?.let { key -> items.indexOfLast { it.sectionKey == key } }
            ?.takeIf { it >= 0 }?.plus(1) ?: items.size
        return items.toMutableList().apply { add(index, item) }
    }

    private suspend fun rewritePlacement(listId: Long, ordered: List<ItemEntity>) {
        ordered.forEachIndexed { index, row -> dao.updatePlacement(row.id, listId, index, row.sectionKey) }
    }

    private fun ListEntity.toDomain(content: AthkarContent) = AthkarList(
        id = id,
        builtInKey = builtInKey,
        customName = customName,
        position = position,
        isOccasion = builtInKey?.let { content.list(it)?.kind } == ListKind.OCCASION
    )

    private fun String?.blankToNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private companion object {
        const val TAG = "Athkar"
        const val MAX_TARGET = 9999
    }
}
