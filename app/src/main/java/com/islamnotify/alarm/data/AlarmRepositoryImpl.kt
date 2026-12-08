package com.islamnotify.alarm.data

import com.islamnotify.alarm.domain.AlarmRepository
import com.islamnotify.alarm.domain.PrayerAlarm
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AlarmRepositoryImpl @Inject constructor(
    private val dao: AlarmDao
) : AlarmRepository {

    override fun observeAll(): Flow<List<PrayerAlarm>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getAll(): List<PrayerAlarm> = dao.getAll().map { it.toDomain() }

    override suspend fun get(id: Long): PrayerAlarm? = dao.get(id)?.toDomain()

    override suspend fun save(alarm: PrayerAlarm): Long =
        if (alarm.id == 0L) {
            dao.insert(alarm.toEntity())
        } else {
            dao.update(alarm.toEntity())
            alarm.id
        }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun restore(alarm: PrayerAlarm) {
        dao.insert(alarm.toEntity())
    }
}
