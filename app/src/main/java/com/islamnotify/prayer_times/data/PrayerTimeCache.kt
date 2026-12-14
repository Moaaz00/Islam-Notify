package com.islamnotify.prayer_times.data

import com.islamnotify.common.data.PrayerInputs
import com.islamnotify.prayer_times.domain.model.PrayerDay
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class StoredPrayerTimes(
    val fingerprint: String,
    val days: Map<String, Map<String, Long>>
)

internal object PrayerTimeCache {
    private val types = PrayerTypes.entries.filterNot { it == PrayerTypes.EMPTY }

    fun encode(inputs: PrayerInputs, days: List<PrayerDay>): String {
        val snapshot = StoredPrayerTimes(inputs.fingerprint, days.associate { day ->
            day.date.toString() to day.times.entries.associate { (type, time) ->
                type.name to time.toEpochSecond()
            }
        })
        return Json.encodeToString(StoredPrayerTimes.serializer(), snapshot)
    }

    fun decode(inputs: PrayerInputs, raw: String?): Map<LocalDate, PrayerDay> {
        if (raw == null) return emptyMap()
        return try {
            val snapshot = Json.decodeFromString(StoredPrayerTimes.serializer(), raw)
            if (snapshot.fingerprint != inputs.fingerprint) return emptyMap()
            snapshot.days.entries.associate { (key, values) ->
                val date = LocalDate.parse(key)
                require(values.size == types.size)
                val times = types.associateWith { type ->
                    val time = Instant.ofEpochSecond(values.getValue(type.name)).atZone(inputs.zone)
                    // Adjustments and night prayers can cross midnight.
                    require(time.second == 0 && time.toLocalDate() in date.minusDays(1)..date.plusDays(1))
                    time
                }
                date to PrayerDay(date, times)
            }
        } catch (_: Exception) {
            // A malformed snapshot is a cache miss. Never log its location data.
            emptyMap()
        }
    }
}
