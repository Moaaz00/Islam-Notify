package com.islamnotify.calendar.presentation

import android.content.Context
import android.icu.text.DateFormatSymbols
import android.icu.util.Calendar
import android.icu.util.ULocale
import com.islamnotify.R
import com.islamnotify.calendar.domain.model.CalendarDay
import com.islamnotify.calendar.domain.model.HijriDate
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/**
 * Locale-aware labels for the calendar. Uses android.icu (API 24+) for weekday/month names and the
 * first day of the week, and the app's own Hijri month names, so the text matches the rest of the
 * app (Arabic digits in Arabic, same month spelling as the main screen).
 */
class CalendarTexts(context: Context) {

    val locale: Locale = context.resources.configuration.locales[0]

    private val numberFormat = NumberFormat.getInstance(locale).apply { isGroupingUsed = false }

    // Without an explicit calendar ICU picks the region's preferred one (islamic-umalqura for SA,
    // persian for IR), which would put Hijri/Persian month names on the Gregorian dates.
    private val gregorianLocale: ULocale =
        ULocale.forLocale(locale).setKeywordValue("calendar", "gregorian")
    private val symbols = DateFormatSymbols.getInstance(gregorianLocale)
    private val hijriMonths: Array<String> = context.resources.getStringArray(R.array.hijri_months_names)
    private val gregorianMonths: Array<String> =
        symbols.getMonths(DateFormatSymbols.STANDALONE, DateFormatSymbols.WIDE)
    private val weekdaysShort: Array<String> =
        symbols.getWeekdays(DateFormatSymbols.STANDALONE, DateFormatSymbols.SHORT)
    private val weekdaysFull: Array<String> =
        symbols.getWeekdays(DateFormatSymbols.FORMAT, DateFormatSymbols.WIDE)
    private val comma = if (locale.language == "ar") "،" else ","

    /** From the locale's region (ICU infers it for a bare language, e.g. Arabic -> Saturday). */
    val firstDayOfWeek: DayOfWeek =
        icuToDayOfWeek(Calendar.getInstance(gregorianLocale).firstDayOfWeek)

    fun number(n: Int): String = numberFormat.format(n.toLong())

    fun hijriMonth(month: Int): String = hijriMonths[month - 1]
    fun gregorianMonth(month: Int): String = gregorianMonths[month - 1]

    fun weekdayShort(day: DayOfWeek): String = weekdaysShort[dayOfWeekToIcu(day)]
    fun weekdayFull(day: DayOfWeek): String = weekdaysFull[dayOfWeekToIcu(day)]

    fun hijriDate(h: HijriDate): String = "${number(h.day)} ${hijriMonth(h.month)} ${number(h.year)}"
    fun gregorianDate(d: LocalDate): String =
        "${number(d.dayOfMonth)} ${gregorianMonth(d.monthValue)} ${number(d.year)}"

    fun withWeekday(date: LocalDate, text: String): String = "${weekdayFull(date.dayOfWeek)}$comma $text"

    /** "Jumada al-Akhirah 1448" / "December 2026". */
    fun hijriMonthTitle(h: HijriDate): String = "${hijriMonth(h.month)} ${number(h.year)}"
    fun gregorianMonthTitle(d: LocalDate): String = "${gregorianMonth(d.monthValue)} ${number(d.year)}"

    /** The other calendar's months covered by a page, e.g. "November – December 2026". */
    fun gregorianSpan(first: CalendarDay, last: CalendarDay): String {
        val a = first.date
        val b = last.date
        return when {
            a.monthValue == b.monthValue && a.year == b.year -> gregorianMonthTitle(a)
            a.year == b.year -> "${gregorianMonth(a.monthValue)} – ${gregorianMonthTitle(b)}"
            else -> "${gregorianMonthTitle(a)} – ${gregorianMonthTitle(b)}"
        }
    }

    fun hijriSpan(first: CalendarDay, last: CalendarDay): String {
        val a = first.hijri
        val b = last.hijri
        return when {
            a.month == b.month && a.year == b.year -> hijriMonthTitle(a)
            a.year == b.year -> "${hijriMonth(a.month)} – ${hijriMonthTitle(b)}"
            else -> "${hijriMonthTitle(a)} – ${hijriMonthTitle(b)}"
        }
    }

    private companion object {
        // ICU weekdays: index 1 = Sunday ... 7 = Saturday. java.time: 1 = Monday ... 7 = Sunday.
        fun dayOfWeekToIcu(day: DayOfWeek): Int = day.value % 7 + 1
        fun icuToDayOfWeek(icu: Int): DayOfWeek = DayOfWeek.of((icu + 5) % 7 + 1)
    }
}
