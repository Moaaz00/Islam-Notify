package com.islamnotify.calendar.domain.model

import java.time.LocalDate

/** Which calendar the month pages follow. Both dates are always shown in every day. */
enum class CalendarMode { HIJRI, GREGORIAN }

/** A Hijri date as the app shows it (the user's Hijri adjustment already applied). */
data class HijriDate(val year: Int, val month: Int, val day: Int)

/**
 * Islamic days marked in the calendar. They mirror the occasions `EventsWorker` notifies about,
 * but on the day itself (the worker notifies the evening before).
 */
enum class IslamicOccasion {
    MUHARRAM_MONTH,
    TASUA,
    ASHURA,
    RAJAB_MONTH,
    RAMADAN_MONTH,
    RAMADAN_LAST_TEN,
    EID_AL_FITR,
    SHAWWAL_FASTING,
    DHU_AL_QADAH_MONTH,
    DHU_AL_HIJJAH_MONTH,
    DHU_AL_HIJJAH_FIRST_TEN,
    ARAFAH,
    EID_AL_ADHA,
    WHITE_DAYS
}

data class CalendarDay(
    val date: LocalDate,
    val hijri: HijriDate,
    val isToday: Boolean,
    val occasions: List<IslamicOccasion>
)

/**
 * One page of the calendar: a Hijri month or a Gregorian month, laid out as 6 weeks.
 *
 * @param cells always 42 entries (6 rows x 7 columns), `null` for the blanks before the first and
 *   after the last day, so every page has the same height.
 * @param days the month's days in order (the non-null [cells]).
 */
data class CalendarMonth(
    val mode: CalendarMode,
    val cells: List<CalendarDay?>,
    val days: List<CalendarDay>
) {
    val first: CalendarDay get() = days.first()
    val last: CalendarDay get() = days.last()
}
