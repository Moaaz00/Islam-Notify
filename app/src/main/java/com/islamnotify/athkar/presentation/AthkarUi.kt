package com.islamnotify.athkar.presentation

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import com.islamnotify.R
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.BuiltInListKeys
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.ReminderMode
import com.islamnotify.athkar.domain.model.ReminderSetting
import java.time.LocalTime
import java.time.temporal.TemporalAccessor
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.util.Locale

/**
 * For athkar text, hadith and virtues: the paragraph direction comes from the text itself, so
 * Arabic reads right-to-left (and aligns right) even in the English UI.
 */
internal val ContentText = TextStyle(textDirection = TextDirection.Content)

/** True when the UI is in Arabic: content then shows Arabic names and virtues. */
@Composable
@ReadOnlyComposable
internal fun isArabicUi(): Boolean = LocalConfiguration.current.locales[0].language == "ar"

@Composable
@ReadOnlyComposable
internal fun uiLocale(): Locale = LocalConfiguration.current.locales[0]

/** Picks the Arabic or English variant; English falls back to Arabic when it's missing. */
@Composable
@ReadOnlyComposable
internal fun localized(ar: String?, en: String?): String? = if (isArabicUi()) ar else en ?: ar

/**
 * When to say [item], for a list whose built-in key is [listKey]: the moment its note names
 * («عند الرجوع من السفر»), or, read outside its occasion list, that occasion («بعد الأكل»).
 */
@Composable
@ReadOnlyComposable
internal fun occasionLabel(item: ListItem, listKey: String?): String? {
    val moment = item.occasion ?: item.sourceOccasion.takeIf { item.sourceListKey != listKey }
    return moment?.let { localized(it.ar, it.en) }
}

/** A number in the UI language's digits (Arabic-Indic in Arabic), like the rest of the app. */
internal fun Int.localized(locale: Locale): String = String.format(locale, "%d", this)

/**
 * The app's arrows (ic_back_arrow, ic_settings_navigation_arrow) are not autoMirrored, so they
 * are flipped here in right-to-left layouts rather than by editing the shared drawables.
 */
@Composable
internal fun Modifier.mirrorInRtl(): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return if (rtl) graphicsLayer { scaleX = -1f } else this
}

/** The app's own drawables for each built-in list; null = the user's own list. */
@DrawableRes
internal fun listIcon(builtInKey: String?): Int? = when (builtInKey) {
    BuiltInListKeys.MORNING -> R.drawable.ic_sunrise2
    BuiltInListKeys.EVENING -> R.drawable.ic_sunset2
    BuiltInListKeys.AFTER_PRAYER -> R.drawable.ic_drawer_mosque
    BuiltInListKeys.SLEEP -> R.drawable.ic_isha2
    BuiltInListKeys.WAKING -> R.drawable.ic_fajr2
    else -> null
}

/** Same icons as the Home screen's prayer cards (getIconForType). */
@DrawableRes
internal fun prayerIcon(prayer: AthkarPrayer): Int = when (prayer) {
    AthkarPrayer.FAJR -> R.drawable.ic_fajr2
    AthkarPrayer.ZUHR -> R.drawable.ic_zuhr2
    AthkarPrayer.ASR -> R.drawable.ic_asr2
    AthkarPrayer.MAGHRIB -> R.drawable.ic_sunset2
    AthkarPrayer.ISHA -> R.drawable.ic_isha2
}

@StringRes
internal fun prayerName(prayer: AthkarPrayer): Int = when (prayer) {
    AthkarPrayer.FAJR -> R.string.fajr_name
    AthkarPrayer.ZUHR -> R.string.zuhr_name
    AthkarPrayer.ASR -> R.string.asr_name
    AthkarPrayer.MAGHRIB -> R.string.sunset_name
    AthkarPrayer.ISHA -> R.string.isha_name
}

/** A short time ("6:00 AM", "٦:٠٠ ص") in the UI locale, with that locale's digits. */
internal fun formatTime(time: TemporalAccessor, locale: Locale): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .withLocale(locale)
        .withDecimalStyle(DecimalStyle.of(locale))
        .format(time)

internal fun formatMinuteOfDay(minuteOfDay: Int, locale: Locale): String =
    formatTime(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60), locale)

/**
 * The reminder line shown under a list card, or null when the reminder is off. Without prayer
 * times an after-prayer reminder really fires at its fixed time, so that is what it says.
 */
internal fun reminderSummary(
    context: Context,
    setting: ReminderSetting?,
    anchor: AthkarPrayer,
    locale: Locale,
    hasPrayerTimes: Boolean
): String? {
    if (setting == null || !setting.enabled) return null
    val mode = if (hasPrayerTimes) setting.mode else ReminderMode.FIXED
    return when (mode) {
        ReminderMode.AFTER_PRAYER -> context.getString(
            R.string.athkar_reminder_after, setting.offsetMinutes, context.getString(prayerName(anchor))
        )
        ReminderMode.FIXED -> context.getString(
            R.string.athkar_reminder_at, formatMinuteOfDay(setting.fixedMinuteOfDay, locale)
        )
    }
}

/** Light tick per count, stronger pulse when a dhikr or a reward level is completed. */
internal class AthkarHaptics(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun tick() = vibrate(longArrayOf(0, 25))
    fun strong() = vibrate(longArrayOf(0, 60, 80, 90))

    private fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }
}
