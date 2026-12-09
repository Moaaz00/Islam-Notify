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

    /**
     * "10 min", "1 h", "1 h 15 min", "2 days 8 h", "1 day 3 h 5 min". Zero parts are left out.
     * [genitive]: the text follows "in" (Arabic "بعد"), which takes دقيقتين / ساعتين / يومين.
     */
    fun duration(context: Context, totalMinutes: Long, genitive: Boolean = false): String {
        val minutes = abs(totalMinutes)
        val d = (minutes / MINUTES_PER_DAY).toInt()
        val h = (minutes % MINUTES_PER_DAY / 60).toInt()
        val m = (minutes % 60).toInt()
        val res = context.resources
        val parts = buildList {
            if (d > 0) add(res.getQuantityString(R.plurals.alarm_days, d, d))
            val hours = if (genitive) R.plurals.alarm_hours_after else R.plurals.alarm_hours
            val mins = if (genitive) R.plurals.alarm_minutes_after else R.plurals.alarm_minutes
            if (h > 0) add(res.getQuantityString(hours, h, h))
            if (m > 0 || (d == 0 && h == 0)) add(res.getQuantityString(mins, m, m))
        }
        // alarm_hours_minutes joins two parts ("%1$s %2$s", "%1$s و%2$s" in Arabic); applied
        // pairwise it also joins three: "2 days 8 h 15 min" / "يومان و8 ساعات و15 دقيقة".
        return parts.reduce { joined, part -> context.getString(R.string.alarm_hours_minutes, joined, part) }
    }

    private const val MINUTES_PER_DAY = 24 * 60L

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
        // Locale digits (Arabic-Indic in Arabic), like the rest of the app.
        return DateTimeFormatter.ofPattern(pattern, locale)
            .withDecimalStyle(java.time.format.DecimalStyle.of(locale))
            .format(time)
    }

    /** "in 10 min"; never negative. */
    fun until(context: Context, now: ZonedDateTime, target: ZonedDateTime): String {
        val minutes = Duration.between(now, target).toMinutes().coerceAtLeast(0)
        return context.getString(R.string.alarm_in, duration(context, minutes, genitive = true))
    }

    /** "Today" / "Tomorrow" / short weekday ("Thu"). */
    fun dayLabel(context: Context, ringAt: ZonedDateTime, now: ZonedDateTime): String {
        val days = java.time.temporal.ChronoUnit.DAYS.between(now.toLocalDate(), ringAt.toLocalDate())
        val locale = context.resources.configuration.locales[0]
        return when (days) {
            0L -> context.getString(R.string.alarm_day_today)
            1L -> context.getString(R.string.alarm_day_tomorrow)
            else -> ringAt.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale)
        }
    }

    /** The app's own prayer icons (as on Home); prayers without one reuse the closest. */
    @androidx.annotation.DrawableRes
    fun iconFor(alarm: PrayerAlarm): Int =
        if (alarm.kind == AlarmKind.FIXED) R.drawable.ic_drawer_clock else iconFor(alarm.prayer)

    @androidx.annotation.DrawableRes
    fun iconFor(type: PrayerTypes): Int = when (type) {
        PrayerTypes.FAJR, PrayerTypes.IQAMA_FAJR -> R.drawable.ic_fajr2
        PrayerTypes.SUNRISE -> R.drawable.ic_sunrise2
        PrayerTypes.DUHA, PrayerTypes.ZUHR, PrayerTypes.IQAMA_ZUHR -> R.drawable.ic_zuhr2
        PrayerTypes.ASR, PrayerTypes.IQAMA_ASR -> R.drawable.ic_asr2
        PrayerTypes.SUNSET, PrayerTypes.IQAMA_SUNSET -> R.drawable.ic_sunset2
        PrayerTypes.ISHA, PrayerTypes.IQAMA_ISHA, PrayerTypes.MIDNIGHT -> R.drawable.ic_isha2
        PrayerTypes.LAST_THIRD -> R.drawable.ic_last_third2
        PrayerTypes.EMPTY -> R.drawable.ic_drawer_clock
    }

    @androidx.annotation.DrawableRes
    fun iconFor(preset: com.islamnotify.alarm.domain.AlarmPreset): Int = when (preset) {
        com.islamnotify.alarm.domain.AlarmPreset.WAKE_FOR_FAJR -> R.drawable.ic_fajr2
        com.islamnotify.alarm.domain.AlarmPreset.QIYAM_AL_LAYL -> R.drawable.ic_last_third2
        com.islamnotify.alarm.domain.AlarmPreset.BEFORE_FAJR_ENDS -> R.drawable.ic_sunrise2
    }

    fun presetName(context: Context, preset: com.islamnotify.alarm.domain.AlarmPreset): String =
        context.getString(
            when (preset) {
                com.islamnotify.alarm.domain.AlarmPreset.WAKE_FOR_FAJR -> R.string.alarm_preset_wake_fajr
                com.islamnotify.alarm.domain.AlarmPreset.QIYAM_AL_LAYL -> R.string.alarm_preset_qiyam
                com.islamnotify.alarm.domain.AlarmPreset.BEFORE_FAJR_ENDS -> R.string.alarm_preset_before_fajr_ends
            }
        )

    fun infoLine(context: Context, info: RingInfo, now: ZonedDateTime): String {
        val at = time(context, info.target)
        val left = duration(context, Duration.between(now, info.target).toMinutes().coerceAtLeast(0), genitive = true)
        return when (info.kind) {
            RingInfo.Kind.STARTS, RingInfo.Kind.NIGHT_ENDS_AT_FAJR ->
                context.getString(R.string.alarm_info_starts, prayerName(context, info.prayer), at, left)
            RingInfo.Kind.SUNRISE -> context.getString(R.string.alarm_info_sunrise, at, left)
            RingInfo.Kind.TIME_ENDS ->
                context.getString(R.string.alarm_info_time_ends, prayerName(context, info.prayer), at, left)
        }
    }
}
