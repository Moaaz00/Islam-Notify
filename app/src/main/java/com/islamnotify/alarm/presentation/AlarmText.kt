package com.islamnotify.alarm.presentation

import android.content.Context
import android.text.format.DateFormat
import com.islamnotify.R
import com.islamnotify.alarm.domain.AlarmKind
import com.islamnotify.alarm.domain.PrayerAlarm
import com.islamnotify.alarm.domain.RingInfo
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Turns alarm data into user-facing text. Pass a localized context
 * (AppUtils.getLocalizedContext()) when used outside an Activity, e.g. in notifications.
 */
object AlarmText {

    fun prayerName(context: Context, type: PrayerTypes): String = context.getString(
        when (type) {
            PrayerTypes.FAJR -> R.string.fajr_name
            PrayerTypes.IQAMA_FAJR -> R.string.iqama_fajr_name
            PrayerTypes.SUNRISE -> R.string.sunrise_name
            PrayerTypes.DUHA -> R.string.duha_name
            PrayerTypes.ZUHR -> R.string.zuhr_name
            PrayerTypes.IQAMA_ZUHR -> R.string.iqama_zuhr_name
            PrayerTypes.ASR -> R.string.asr_name
            PrayerTypes.IQAMA_ASR -> R.string.iqama_asr_name
            PrayerTypes.SUNSET -> R.string.sunset_name
            PrayerTypes.IQAMA_SUNSET -> R.string.iqama_sunset_name
            PrayerTypes.ISHA -> R.string.isha_name
            PrayerTypes.IQAMA_ISHA -> R.string.iqama_isha_name
            PrayerTypes.MIDNIGHT -> R.string.midnight_name
            PrayerTypes.LAST_THIRD -> R.string.last_third_name
            PrayerTypes.EMPTY -> R.string.alarm_default_title
        }
    )

    /** "10 min", "1 h", "1 h 15 min". */
    fun duration(context: Context, totalMinutes: Long): String {
        val minutes = abs(totalMinutes)
        val h = (minutes / 60).toInt()
        val m = (minutes % 60).toInt()
        val res = context.resources
        return when {
            h == 0 -> res.getQuantityString(R.plurals.alarm_minutes, m, m)
            m == 0 -> res.getQuantityString(R.plurals.alarm_hours, h, h)
            else -> context.getString(
                R.string.alarm_hours_minutes,
                res.getQuantityString(R.plurals.alarm_hours, h, h),
                res.getQuantityString(R.plurals.alarm_minutes, m, m)
            )
        }
    }

    /** "10 min before Fajr" / "At Iqama al-Dhuhr" / "Fixed time". */
    fun rule(context: Context, alarm: PrayerAlarm): String {
        if (alarm.kind == AlarmKind.FIXED) return context.getString(R.string.alarm_fixed_time)
        val prayer = prayerName(context, alarm.prayer)
        val offset = alarm.offsetMinutes.toLong()
        return when {
            offset < 0 -> context.getString(R.string.alarm_rule_before, duration(context, offset), prayer)
            offset > 0 -> context.getString(R.string.alarm_rule_after, duration(context, offset), prayer)
            else -> context.getString(R.string.alarm_rule_at, prayer)
        }
    }

    /** The name to show, or null when there is nothing beyond the rule (see [showsNameLine]). */
    fun name(context: Context, alarm: PrayerAlarm): String? = when {
        alarm.name.isNotBlank() -> alarm.name
        alarm.kind == AlarmKind.PRAYER -> prayerName(context, alarm.prayer)
        else -> null
    }

    /** The list card hides an automatic prayer name, because the rule line already says it. */
    fun showsNameLine(alarm: PrayerAlarm): Boolean = alarm.name.isNotBlank()

    /** Title of the ringing screen / notification. */
    fun ringTitle(context: Context, alarms: List<PrayerAlarm>): String =
        alarms.mapNotNull { name(context, it) }.distinct().joinToString(" · ")
            .ifBlank { context.getString(R.string.alarm_default_title) }

    fun time(context: Context, time: ZonedDateTime): String {
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
        val locale = context.resources.configuration.locales[0]
        return DateTimeFormatter.ofPattern(pattern, locale).format(time)
    }

    /** "in 10 min"; never negative. */
    fun until(context: Context, now: ZonedDateTime, target: ZonedDateTime): String {
        val minutes = Duration.between(now, target).toMinutes().coerceAtLeast(0)
        return context.getString(R.string.alarm_in, duration(context, minutes))
    }

    fun infoLine(context: Context, info: RingInfo, now: ZonedDateTime): String {
        val at = time(context, info.target)
        val left = duration(context, Duration.between(now, info.target).toMinutes().coerceAtLeast(0))
        return when (info.kind) {
            RingInfo.Kind.STARTS, RingInfo.Kind.NIGHT_ENDS_AT_FAJR ->
                context.getString(R.string.alarm_info_starts, prayerName(context, info.prayer), at, left)
            RingInfo.Kind.SUNRISE -> context.getString(R.string.alarm_info_sunrise, at, left)
            RingInfo.Kind.TIME_ENDS ->
                context.getString(R.string.alarm_info_time_ends, prayerName(context, info.prayer), at, left)
        }
    }
}
