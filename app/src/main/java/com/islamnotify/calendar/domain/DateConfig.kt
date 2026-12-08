package com.islamnotify.calendar.domain

import com.islamnotify.calendar.domain.model.CalendarMode

data class DateConfig(
    var hijriOffset: Int = 0,
    /** Which calendar the calendar screen's pages follow. Read-only here: save it with CalendarRepository.saveCalendarMode. */
    var calendarMode: CalendarMode = CalendarMode.HIJRI
)
