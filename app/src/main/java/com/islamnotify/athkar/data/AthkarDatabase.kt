package com.islamnotify.athkar.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * The athkar feature's own database file ("athkar.db"), separate from every other feature's.
 *
 * Built-in lists are copied in on first use; their items point at the shipped content by
 * ([ItemEntity.sourceListKey], [ItemEntity.dhikrId]) instead of copying the text, so corrected
 * text in an app update still reaches lists the user has edited.
 */
@Database(
    entities = [ListEntity::class, ItemEntity::class, ProgressEntity::class],
    // Still 1: athkar.db has never shipped, so schema changes edit v1 in place. Real versioning
    // (and migrations) start after the first release that contains athkar.
    version = 1,
    exportSchema = true
)
abstract class AthkarDatabase : RoomDatabase() {
    abstract fun dao(): AthkarDao

    companion object {
        const val NAME = "athkar.db"
    }
}

@Entity(tableName = "lists", indices = [Index(value = ["builtInKey"], unique = true)])
data class ListEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Built-in list key, or null for the user's own list. Unique, so seeding can't duplicate. */
    val builtInKey: String?,
    val customName: String?,
    val position: Int
)

@Entity(
    tableName = "items",
    foreignKeys = [ForeignKey(
        entity = ListEntity::class,
        parentColumns = ["id"],
        childColumns = ["listId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("listId")]
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val listId: Long,
    val position: Int,
    val sectionKey: String?,
    /** Built-in list whose version of the dhikr this item shows (null for the user's own dhikr). */
    val sourceListKey: String?,
    val dhikrId: String?,
    val customText: String?,
    val customVirtue: String?,
    val customReference: String?,
    val target: Int,
    val customTranslation: String? = null
)

@Entity(
    tableName = "progress",
    primaryKeys = ["itemId", "sessionKey"],
    foreignKeys = [ForeignKey(
        entity = ItemEntity::class,
        parentColumns = ["id"],
        childColumns = ["itemId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(value = ["listId", "sessionKey"]), Index("sessionKey")]
)
data class ProgressEntity(
    val itemId: Long,
    val sessionKey: String,
    val listId: Long,
    val count: Int
)

@Dao
interface AthkarDao {

    // ---- lists ----

    @Query("SELECT * FROM lists ORDER BY position, id")
    fun observeLists(): Flow<List<ListEntity>>

    @Query("SELECT * FROM lists ORDER BY position, id")
    suspend fun getLists(): List<ListEntity>

    @Query("SELECT * FROM lists WHERE id = :id")
    suspend fun getList(id: Long): ListEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM lists")
    suspend fun maxListPosition(): Int

    @Insert
    suspend fun insertList(list: ListEntity): Long

    @Query("UPDATE lists SET customName = :name WHERE id = :id AND builtInKey IS NULL")
    suspend fun renameList(id: Long, name: String)

    @Query("DELETE FROM lists WHERE id = :id AND builtInKey IS NULL")
    suspend fun deleteCustomList(id: Long)

    // ---- items ----

    @Query("SELECT * FROM items WHERE listId = :listId ORDER BY position, id")
    fun observeItems(listId: Long): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE listId = :listId ORDER BY position, id")
    suspend fun getItems(listId: Long): List<ItemEntity>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun getItem(id: Long): ItemEntity?

    @Insert
    suspend fun insertItems(items: List<ItemEntity>)

    @Insert
    suspend fun insertItem(item: ItemEntity): Long

    @Query("UPDATE items SET position = :position, sectionKey = :sectionKey WHERE id = :id AND listId = :listId")
    suspend fun updatePlacement(id: Long, listId: Long, position: Int, sectionKey: String?)

    @Query("UPDATE items SET target = MIN(MAX(target + :delta, 1), :max) WHERE id = :id")
    suspend fun adjustTarget(id: Long, delta: Int, max: Int)

    @Query("UPDATE items SET target = :target WHERE id = :id")
    suspend fun updateTarget(id: Long, target: Int)

    @Query(
        "UPDATE items SET customText = :text, customVirtue = :virtue, customReference = :reference, " +
            "customTranslation = :translation, target = :target WHERE id = :id AND dhikrId IS NULL"
    )
    suspend fun updateCustom(id: Long, text: String, virtue: String?, reference: String?, translation: String?, target: Int)

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun deleteItem(id: Long)

    @Query("DELETE FROM items WHERE listId = :listId")
    suspend fun deleteItemsOf(listId: Long)

    // ---- progress ----

    @Query("SELECT * FROM progress WHERE listId = :listId AND sessionKey = :sessionKey")
    fun observeProgress(listId: Long, sessionKey: String): Flow<List<ProgressEntity>>

    /** Rows whose session belongs to one athkar day: "2026-12-08" and "2026-12-08#maghrib". */
    @Query("SELECT * FROM progress WHERE sessionKey = :date OR sessionKey LIKE :date || '#%'")
    fun observeDayProgress(date: String): Flow<List<ProgressEntity>>

    @Upsert
    suspend fun upsertProgress(progress: ProgressEntity)

    @Query("DELETE FROM progress WHERE itemId = :itemId AND sessionKey = :sessionKey")
    suspend fun deleteProgress(itemId: Long, sessionKey: String)

    @Query("SELECT * FROM progress WHERE itemId = :itemId")
    suspend fun getProgressOfItem(itemId: Long): List<ProgressEntity>

    @Insert
    suspend fun insertProgress(rows: List<ProgressEntity>)

    @Query("DELETE FROM progress WHERE listId = :listId AND (sessionKey = :date OR sessionKey LIKE :date || '#%')")
    suspend fun deleteDay(listId: Long, date: String)

    @Query("DELETE FROM progress WHERE listId = :listId AND sessionKey = :sessionKey")
    suspend fun deleteSession(listId: Long, sessionKey: String)

    @Query("DELETE FROM progress WHERE listId = :listId")
    suspend fun deleteProgressOfList(listId: Long)

    /** ISO dates sort as text, and the date is always the key's first 10 characters. */
    @Query("DELETE FROM progress WHERE substr(sessionKey, 1, 10) < :keepFrom")
    suspend fun deleteProgressBefore(keepFrom: String)
}
