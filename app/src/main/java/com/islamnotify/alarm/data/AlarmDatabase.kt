package com.islamnotify.alarm.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.AlarmSound
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.DayOfWeek
import kotlinx.coroutines.flow.Flow

/**
 * The alarm feature's own database file ("alarms.db"). Kept separate from any other feature's
 * database so parallel features can evolve their schemas without touching this one.
 */
@Database(
    entities = [AlarmEntity::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
    exportSchema = true
)
abstract class AlarmDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao

    companion object {
        const val NAME = "alarms.db"
    }
}

@Entity(tableName = "alarms")
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val prayer: String,
    val offsetMinutes: Int,
    val hour: Int,
    val minute: Int,
    /** Bit (DayOfWeek.value - 1) set per ringing day; 0 = once. */
    val repeatDays: Int,
    val enabled: Boolean,
    val name: String,
    val nameIsCustom: Boolean,
    val sound: String,
    val vibrate: Boolean,
    val gentleStart: Boolean,
    val maxSnoozes: Int,
    val lastSnoozeMinutes: Int,
    val skippedPrayerEpochDay: Long? = null,
    val skipUntil: Long?,
    val nextRingAt: Long?,
    val nextRingPrayerEpochDay: Long?,
    val lastRingPrayerEpochDay: Long?,
    val snoozedUntil: Long?,
    val snoozeCount: Int,
    val ringingSince: Long?
)

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY id")
    fun observeAll(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms ORDER BY id")
    suspend fun getAll(): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun get(id: Long): AlarmEntity?

    @Insert
    suspend fun insert(entity: AlarmEntity): Long

    @Update
    suspend fun update(entity: AlarmEntity)

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun delete(id: Long)
}

internal fun Set<DayOfWeek>.toBits(): Int = fold(0) { bits, day -> bits or (1 shl (day.value - 1)) }

internal fun Int.toDays(): Set<DayOfWeek> =
    DayOfWeek.values().filter { this and (1 shl (it.value - 1)) != 0 }.toSet()

internal fun AlarmEntity.toDomain() = PrayerAlarm(
    id = id,
    kind = AlarmKind.entries.find { it.name == kind } ?: AlarmKind.PRAYER,
    prayer = PrayerTypes.entries.find { it.name == prayer } ?: PrayerTypes.FAJR,
    offsetMinutes = offsetMinutes,
    hour = hour,
    minute = minute,
    repeatDays = repeatDays.toDays(),
    enabled = enabled,
    name = name,
    nameIsCustom = nameIsCustom,
    sound = AlarmSound.decode(sound),
    vibrate = vibrate,
    gentleStart = gentleStart,
    maxSnoozes = maxSnoozes,
    lastSnoozeMinutes = lastSnoozeMinutes,
    skippedPrayerEpochDay = skippedPrayerEpochDay,
    skipUntil = skipUntil,
    nextRingAt = nextRingAt,
    nextRingPrayerEpochDay = nextRingPrayerEpochDay,
    lastRingPrayerEpochDay = lastRingPrayerEpochDay,
    snoozedUntil = snoozedUntil,
    snoozeCount = snoozeCount,
    ringingSince = ringingSince
)

internal fun PrayerAlarm.toEntity() = AlarmEntity(
    id = id,
    kind = kind.name,
    prayer = prayer.name,
    offsetMinutes = offsetMinutes,
    hour = hour,
    minute = minute,
    repeatDays = repeatDays.toBits(),
    enabled = enabled,
    name = name,
    nameIsCustom = nameIsCustom,
    sound = sound.encode(),
    vibrate = vibrate,
    gentleStart = gentleStart,
    maxSnoozes = maxSnoozes,
    lastSnoozeMinutes = lastSnoozeMinutes,
    skippedPrayerEpochDay = skippedPrayerEpochDay,
    skipUntil = skipUntil,
    nextRingAt = nextRingAt,
    nextRingPrayerEpochDay = nextRingPrayerEpochDay,
    lastRingPrayerEpochDay = lastRingPrayerEpochDay,
    snoozedUntil = snoozedUntil,
    snoozeCount = snoozeCount,
    ringingSince = ringingSince
)
