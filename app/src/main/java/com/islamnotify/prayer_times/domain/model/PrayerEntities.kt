package com.islamnotify.prayer_times.domain.model

data class PrayerEntities(
    var fajr: PrayerData,
    var iqamaFajr: PrayerData,
    var sunrise: PrayerData,
    var duha: PrayerData,
    var zuhr: PrayerData,
    var iqamaZuhr: PrayerData,
    var asr: PrayerData,
    var iqamaAsr: PrayerData,
    var sunset: PrayerData,
    var iqamaSunset: PrayerData,
    var isha: PrayerData,
    var iqamaIsha: PrayerData,
    var midnight: PrayerData,
    var lastThird: PrayerData,
    val days: List<PrayerDay> = emptyList()
)

/** Keep the configured order for a tie (e.g. a zero-minute iqama offset). */
fun PrayerEntities.nextEvent(types: List<PrayerTypes>, nowMillis: Long): NextPrayerData {
    val next = types.flatMap { type ->
        days.mapNotNull { day -> day[type]?.let { type to it } }
    }.filter { it.second.toInstant().toEpochMilli() > nowMillis }
        .minByOrNull { it.second.toInstant() } ?: return NextPrayerData()
    return NextPrayerData(
        type = next.first,
        time = next.second.format(PrayerTimes.HH_MM),
        millis = next.second.toInstant().toEpochMilli()
    )
}
