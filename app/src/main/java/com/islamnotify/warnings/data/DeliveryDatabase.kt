package com.islamnotify.warnings.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import com.islamnotify.warnings.domain.DeliveryKey
import com.islamnotify.warnings.domain.DeliveryRecord
import com.islamnotify.warnings.domain.DeliverySource
import com.islamnotify.warnings.domain.DeliveryState
import kotlinx.coroutines.flow.Flow

/** The delivery log's own database file ("delivery_log.db"); records older than 21 days are deleted. */
@Database(entities = [DeliveryEntity::class], version = 1, exportSchema = true)
abstract class DeliveryDatabase : RoomDatabase() {
    abstract fun deliveryDao(): DeliveryDao

    companion object {
        const val NAME = "delivery_log.db"
    }
}

@Entity(
    tableName = "deliveries",
    indices = [Index("source", "slot"), Index("state"), Index("dueAt")]
)
data class DeliveryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    val slot: String,
    val dueAt: Long,
    val plannedAt: Long,
    val plannedElapsed: Long,
    val bootCount: Int,
    val appVersion: Long,
    val exact: Boolean,
    val state: String,
    val firedAt: Long?
)

@Dao
interface DeliveryDao {
    @Query("SELECT * FROM deliveries WHERE source = :source AND slot = :slot")
    suspend fun slot(source: String, slot: String): List<DeliveryEntity>

    @Query("SELECT * FROM deliveries WHERE state = 'PENDING' AND (:source IS NULL OR source = :source)")
    suspend fun pending(source: String?): List<DeliveryEntity>

    @Query("SELECT * FROM deliveries WHERE dueAt >= :since")
    suspend fun since(since: Long): List<DeliveryEntity>

    /** Emits again after every write, so the battery episode is checked again. */
    @Query("SELECT COUNT(*) FROM deliveries")
    fun observeCount(): Flow<Int>

    @Insert
    suspend fun insert(entity: DeliveryEntity): Long

    @Update
    suspend fun update(entities: List<DeliveryEntity>)

    @Query("DELETE FROM deliveries WHERE dueAt < :before")
    suspend fun deleteBefore(before: Long): Int
}

internal fun DeliveryEntity.toDomain() = DeliveryRecord(
    id = id,
    key = DeliveryKey(DeliverySource.valueOf(source), slot),
    dueAt = dueAt,
    plannedAt = plannedAt,
    plannedElapsed = plannedElapsed,
    bootCount = bootCount,
    appVersion = appVersion,
    exact = exact,
    state = DeliveryState.valueOf(state),
    firedAt = firedAt
)

internal fun DeliveryRecord.toEntity() = DeliveryEntity(
    id = id,
    source = key.source.name,
    slot = key.slot,
    dueAt = dueAt,
    plannedAt = plannedAt,
    plannedElapsed = plannedElapsed,
    bootCount = bootCount,
    appVersion = appVersion,
    exact = exact,
    state = state.name,
    firedAt = firedAt
)
