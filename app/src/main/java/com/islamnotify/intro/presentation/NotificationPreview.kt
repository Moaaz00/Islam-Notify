package com.islamnotify.intro.presentation

import android.app.Notification
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.islamnotify.R
import com.islamnotify.calendar.domain.CalendarRepository
import com.islamnotify.common.domain.CrashReporter
import com.islamnotify.location.domain.model.SavedLocation
import com.islamnotify.notification.data.PrayerNotificationRenderer
import com.islamnotify.notification.domain.PrayerNotificationCalculator
import com.islamnotify.prayer_times.domain.PrayerDataRepository
import com.islamnotify.prayer_times.domain.PrayerDataResult
import com.islamnotify.prayer_times.domain.PrayerDataUseCase
import com.islamnotify.prayer_times.util.PrayerUtils.toPrayersEntities
import com.islamnotify.ui.theme.isDark
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.time.ZonedDateTime
import javax.inject.Inject

/**
 * The intro's picture of the prayer notification: the real one, built by
 * [PrayerNotificationRenderer] for the saved place, as the notification work would build it. Read
 * only: nothing is posted, and today's times are calculated without touching the cache.
 */
class NotificationPreviewSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val prayerDataRepository: PrayerDataRepository,
    private val prayerDataUseCase: PrayerDataUseCase,
    private val calendarRepository: CalendarRepository,
    private val crashReporter: CrashReporter
) {

    /** The notification for [place] now, in the app's language; null when the times can't be calculated. */
    suspend fun build(place: SavedLocation): Notification? = try {
        val now = ZonedDateTime.now()
        val result = prayerDataRepository.getPrayerTimesForDate(
            now.toLocalDate(), place.latitude, place.longitude, place.countryCode
        )
        val state = (result as? PrayerDataResult.Success)?.let {
            PrayerNotificationCalculator.compute(
                times = PrayerNotificationCalculator.eventTimes(it.prayerTimes.toPrayersEntities("NotificationPreviewSource")),
                events = prayerDataUseCase.getNextEventTypes(),
                now = now
            )
        }
        state?.let {
            val hijri = calendarRepository.getHijriDate()
            PrayerNotificationRenderer(context).build(
                state = it,
                nowMillis = now.toInstant().toEpochMilli(),
                hijriDate = "${hijri.formatedDayOfMonth} ${hijri.monthName} ${hijri.formatedYear}",
                locationName = place.name.orEmpty()
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        crashReporter.recordNonFatal(e)
        null
    }
}

/**
 * [notification] drawn the way the notification shade draws it: Android's header (icon, app name,
 * date and city) above the expanded view, light or dark like the app's theme.
 *
 * The views' notification text colours follow the night mode of the configuration they are inflated
 * in (API 29+), not the theme, so they get a configuration that matches the app's theme. Below API 29
 * they are always dark on light, as in the shade then, so the card stays light there.
 */
@Composable
fun PrayerNotificationPreview(
    notification: Notification,
    onFailed: (Throwable) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dark = MaterialTheme.colorScheme.isDark && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val description = stringResource(R.string.intro_notification_preview)
    val subText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
    // Inflated once per notification, theme, and configuration, not on every recomposition (that
    // would restart the countdown).
    val themed = remember(context, dark, configuration) { previewContext(context, dark) }
    val expanded: Result<View>? = remember(notification, themed) {
        @Suppress("DEPRECATION") // The custom expanded view the renderer set; there is no other getter.
        notification.bigContentView?.let { views ->
            try {
                Result.success(views.apply(themed, FrameLayout(themed)))
            } catch (e: RuntimeException) {
                Result.failure(e)
            }
        }
    }
    LaunchedEffect(expanded) { expanded?.exceptionOrNull()?.let(onFailed) }
    // Never draw a header-only card with blank content if the expanded RemoteViews is missing or failed to inflate.
    val view = expanded?.getOrNull() ?: return
    // The app's own surface when the card matches its theme; the platform theme's when a dark app
    // theme gets the light card (below API 29).
    val matchesApp = dark == MaterialTheme.colorScheme.isDark
    val cardColor = if (matchesApp) MaterialTheme.colorScheme.surface else Color(themed.themeColor(android.R.attr.colorBackground))
    val headerColor = if (matchesApp) MaterialTheme.colorScheme.onSurfaceVariant else Color(themed.themeColor(android.R.attr.textColorSecondary))

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        // One item for TalkBack: a picture of the notification.
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = description }
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.notification_icon),
                    contentDescription = null,
                    tint = colorResource(R.color.light_green),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = listOfNotNull(stringResource(R.string.app_name), subText).joinToString(HEADER_SEPARATOR),
                    style = MaterialTheme.typography.bodySmall,
                    color = headerColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            // Keyed on the inflated view so AndroidView mounts it in factory rather than swapping
            // children out of an existing FrameLayout during HorizontalPager layout/scroll passes.
            key(view) {
                AndroidView(
                    factory = { hostContext ->
                        FrameLayout(hostContext).apply {
                            (view.parent as? ViewGroup)?.removeView(view)
                            addView(view)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }
        }
    }
}

/** [context] in a light or [dark] platform theme, with the night mode to match. */
private fun previewContext(context: Context, dark: Boolean): Context {
    val configuration = Configuration(context.resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
    }
    return ContextThemeWrapper(
        context.createConfigurationContext(configuration),
        if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light
    )
}

private fun Context.themeColor(attr: Int): Int {
    val values = obtainStyledAttributes(intArrayOf(attr))
    try {
        return values.getColor(0, 0)
    } finally {
        values.recycle()
    }
}

/** Android joins the header's items with a bullet. */
private const val HEADER_SEPARATOR = " • "
