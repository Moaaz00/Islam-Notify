package com.islamnotify.intro.presentation

import android.app.Notification
import android.content.Context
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
 * date and city) above the expanded view. The views take their text colours from a light or dark
 * platform theme that matches the app's theme, on a matching surface.
 */
@Composable
fun PrayerNotificationPreview(
    notification: Notification,
    onFailed: (Throwable) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.isDark
    val description = stringResource(R.string.intro_notification_preview)
    val subText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
    // Inflated once per notification and theme, not on every recomposition (that would restart
    // the countdown).
    val expanded: Result<View>? = remember(notification, dark) {
        @Suppress("DEPRECATION") // The custom expanded view the renderer set; there is no other getter.
        notification.bigContentView?.let { views ->
            val themed = ContextThemeWrapper(
                context,
                if (dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light
            )
            try {
                Result.success(views.apply(themed, FrameLayout(themed)))
            } catch (e: RuntimeException) {
                Result.failure(e)
            }
        }
    }
    LaunchedEffect(expanded) { expanded?.exceptionOrNull()?.let(onFailed) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            expanded?.getOrNull()?.let { view ->
                AndroidView(
                    factory = { FrameLayout(it) },
                    update = { frame ->
                        if (frame.getChildAt(0) !== view) {
                            frame.removeAllViews()
                            (view.parent as? ViewGroup)?.removeView(view)
                            frame.addView(view)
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

/** Android joins the header's items with a bullet. */
private const val HEADER_SEPARATOR = " • "
