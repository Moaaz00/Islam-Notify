package com.islamnotify.events.domain

import com.islamnotify.R
import com.islamnotify.calendar.domain.HijriCalendar
import com.islamnotify.events.util.EventsUtils
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.DayOfWeek
import java.time.LocalDate

internal object EventReminders {
    fun forDate(date: LocalDate, hijriOffset: Int, eventFlags: EventFlags): List<EventsData> {
        val hijri = HijriCalendar.toHijri(date, hijriOffset)
        val hDayOfMonth = hijri.day
        val hMonth = hijri.month
        val hYear = hijri.year

        val isRamadan = (hMonth == 8 && hDayOfMonth == HijriCalendar.monthLength(hYear, 8)) || hMonth == 9
        val isFirstEid = hMonth == 9 && hDayOfMonth == HijriCalendar.monthLength(hYear, 9)
        val isSecondEid = hMonth == 12 && hDayOfMonth in 9..12
        val isAcceptableFasting = !isRamadan && !isFirstEid && !isSecondEid

        return buildList {
            // monday fasting
            add(EventsData(
                titleResId = R.string.monday_fasting_title,
                subtitleResId = R.string.monday_thursday_fasting_subtitle,
                requestCode = EventsUtils.MONDAY_REQUEST_CODE_NOTIFICATION_ID,
                isToday = date.dayOfWeek == DayOfWeek.SUNDAY && isAcceptableFasting,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.mondayFasting
            ))

            // thursday fasting
            add(EventsData(
                titleResId = R.string.thursday_fasting_title,
                subtitleResId = R.string.monday_thursday_fasting_subtitle,
                requestCode = EventsUtils.THURSDAY_REQUEST_CODE_NOTIFICATION_ID,
                isToday = date.dayOfWeek == DayOfWeek.WEDNESDAY && isAcceptableFasting,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.thursdayFasting
            ))

            //white days fasting
            add(EventsData(
                titleResId = R.string.white_days_fasting_title,
                subtitleResId = R.string.white_days_fasting_subtitle,
                requestCode = EventsUtils.WHITE_DAYS_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == 12 && isAcceptableFasting,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.whiteDaysFasting
            ))

            //arfa fasting
            add(EventsData(
                titleResId = R.string.arfa_fasting_title,
                subtitleResId = R.string.arfa_fasting_subtitle,
                requestCode = EventsUtils.ARAFAH_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == 8 && hMonth == 12,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.arafaFasting
            ))

            // tasua fasting
            add(EventsData(
                titleResId = R.string.tasua_fasting_title,
                subtitleResId = R.string.tasua_fasting_subtitle,
                requestCode = EventsUtils.TASUA_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == 8 && hMonth == 1,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.tasuaFasting
            ))

            //ashora fasting
            add(EventsData(
                titleResId = R.string.ashora_fasting_title,
                subtitleResId = R.string.ashora_fasting_subtitle,
                requestCode = EventsUtils.ASHORA_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == 9 && hMonth == 1,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.ashoraFasting
            ))

            // shawwal fasting
            add(EventsData(
                titleResId = R.string.shawwal_fasting_title,
                subtitleResId = R.string.shawwal_fasting_subtitle,
                requestCode = EventsUtils.SHAWWAL_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == 1 && hMonth == 10,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.shawwalFasting
            ))

            // ramadan
            add(EventsData(
                titleResId = R.string.ramadan_event_title,
                subtitleResId = R.string.ramadan_event_subtitle,
                requestCode = EventsUtils.RAMADAN_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == HijriCalendar.monthLength(hYear,8) && hMonth == 8,
                trigger = PrayerTypes.SUNSET,
                isEnabled = eventFlags.ramadanEvent
            ))


            // ramadan last 10 days
            add(EventsData(
                titleResId = R.string.ramadan_last_10_days_event_title,
                subtitleResId = R.string.ramadan_last_10_days_event_subtitle,
                requestCode = EventsUtils.RAMADAN_LAST_10_DAYS_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == 19 && hMonth == 9,
                trigger = PrayerTypes.SUNSET,
                isEnabled = eventFlags.ramdanLast10DaysEvent
            ))

            // first 10 days of dhu al hijjah
            add(EventsData(
                titleResId = R.string.dhu_al_hijjah_first_10_days_event_title,
                subtitleResId = R.string.dhu_al_hijjah_first_10_days_event_subtitle,
                requestCode = EventsUtils.DHU_AL_HIJJA_FIRST_10_DAYS_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == HijriCalendar.monthLength(hYear,11) && hMonth == 11,
                trigger = PrayerTypes.SUNSET,
                isEnabled = eventFlags.dhuAlHijjahFirst10DaysEvent
            ))

            // eid al fitr
            add(EventsData(
                titleResId = R.string.eid_al_fitr_event_title,
                subtitleResId = R.string.eids_event_subtitle,
                requestCode = EventsUtils.EID_AL_FITR_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == HijriCalendar.monthLength(hYear,9) && hMonth == 9,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.eidAlFitrEvent
            ))

            // eid al adha
            add(EventsData(
                titleResId = R.string.eid_al_adha_event_title,
                subtitleResId = R.string.eids_event_subtitle,
                requestCode = EventsUtils.EID_AL_ADHA_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == 9 && hMonth == 12,
                trigger = PrayerTypes.ISHA,
                isEnabled = eventFlags.eidAlAdhaEvent
            ))

            // friday
            add(EventsData(
                titleResId = R.string.friday_event_title,
                subtitleResId = R.string.friday_event_subtitle,
                requestCode = EventsUtils.FRIDAY_REQUEST_CODE_NOTIFICATION_ID,
                isToday = date.dayOfWeek == DayOfWeek.FRIDAY,
                trigger = PrayerTypes.SUNRISE,
                isEnabled = eventFlags.fridayEvent
            ))

            // muharram sacred month
            add(EventsData(
                titleResId = R.string.muharram_event_title,
                subtitleResId = R.string.sacred_months_event_subtitle,
                requestCode = EventsUtils.MUHARRAM_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == HijriCalendar.monthLength(hYear,12) && hMonth == 12,
                trigger = PrayerTypes.SUNSET,
                isEnabled = eventFlags.muharramEvent
            ))

            // rajab sacred month
            add(EventsData(
                titleResId = R.string.rajab_event_title,
                subtitleResId = R.string.sacred_months_event_subtitle,
                requestCode = EventsUtils.RAJAB_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == HijriCalendar.monthLength(hYear,6) && hMonth == 6,
                trigger = PrayerTypes.SUNSET,
                isEnabled = eventFlags.rajabEvent
            ))

            // dhu al qadah sacred month
            add(EventsData(
                titleResId = R.string.dhu_al_qadah_event_title,
                subtitleResId = R.string.sacred_months_event_subtitle,
                requestCode = EventsUtils.DHU_AL_QIDA_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == HijriCalendar.monthLength(hYear,10) && hMonth == 10,
                trigger = PrayerTypes.SUNSET,
                isEnabled = eventFlags.dhuAlQidaEvent
            ))

            // dhu al hijjah sacred month
            add(EventsData(
                titleResId = R.string.dhu_al_hijjah_event_title,
                subtitleResId = R.string.sacred_months_event_subtitle,
                requestCode = EventsUtils.DHU_AL_HIJJA_REQUEST_CODE_NOTIFICATION_ID,
                isToday = hDayOfMonth == HijriCalendar.monthLength(hYear,11) && hMonth == 11,
                trigger = PrayerTypes.SUNSET,
                isEnabled = eventFlags.dhuAlHijjahEvent
            ))
        }
    }
}
