package com.islamnotify.calendar.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.islamnotify.R
import com.islamnotify.calendar.domain.DateConfig
import com.islamnotify.calendar.domain.HijriCalendar
import com.islamnotify.calendar.domain.IslamicOccasions
import com.islamnotify.calendar.domain.MonthBuilder
import com.islamnotify.calendar.domain.model.CalendarDay
import com.islamnotify.calendar.domain.model.CalendarMode
import com.islamnotify.calendar.domain.model.CalendarMonth
import com.islamnotify.calendar.domain.model.IslamicOccasion
import com.islamnotify.main.presentation.HeaderControlFill
import com.islamnotify.main.presentation.HeaderControlHairline
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.main.presentation.formatTime
import com.islamnotify.main.presentation.getIconForType
import com.islamnotify.main.presentation.isPrayerCardActive
import com.islamnotify.main.presentation.rememberHeaderDeepAccentColor
import com.islamnotify.main.presentation.tightTextStyle
import com.islamnotify.prayer_times.domain.model.PrayerTimes
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import com.islamnotify.ui.theme.ExtendedTheme
import com.islamnotify.ui.theme.isDark
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs

private val CellHeight = 52.dp

/**
 * The calendar destination. Self-contained so it can be dropped into the bottom navigation bar:
 * pass [onBack] only while it is shown as a pushed screen (a tab has no back arrow).
 */
@Composable
fun CalendarRoute(
    onBack: (() -> Unit)? = null,
    viewModel: CalendarViewModel = hiltViewModel()
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val config by viewModel.config.collectAsState()
    val selected by viewModel.selectedDate.collectAsState()
    val today by viewModel.today.collectAsState()
    val prayerState by viewModel.prayerState.collectAsState()

    CalendarScreen(
        config = config,
        selected = selected,
        today = today,
        prayerState = prayerState,
        onBack = onBack,
        onSelect = viewModel::selectDate,
        onToday = viewModel::goToToday,
        onModeChange = viewModel::setMode,
        onMonthShown = viewModel::onMonthShown
    )
}

@Composable
fun CalendarScreen(
    config: DateConfig?,
    selected: LocalDate,
    today: LocalDate,
    prayerState: DayPrayerState,
    onBack: (() -> Unit)?,
    onSelect: (LocalDate) -> Unit,
    onToday: () -> Unit,
    onModeChange: (CalendarMode) -> Unit,
    onMonthShown: (first: LocalDate, last: LocalDate) -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val texts = remember(context, configuration) { CalendarTexts(context) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = ExtendedTheme.colors.backgroundGradient))
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            CalendarHeader(
                mode = config?.calendarMode,
                showToday = selected != today,
                onBack = onBack,
                onToday = onToday,
                onModeChange = onModeChange
            )

            Box(modifier = Modifier.weight(1f)) {
                // Same layering as the main screen's prayer sheet.
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset(y = (-1).dp),
                    color = Color.White.copy(alpha = ExtendedTheme.colors.bg_alpha)
                ) { }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (config != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 16.dp, start = 16.dp, end = 16.dp)
                        ) {
                            // A new pager per mode: Hijri and Gregorian pages are numbered differently.
                            key(config.calendarMode) {
                                MonthSection(
                                    mode = config.calendarMode,
                                    offset = config.hijriOffset,
                                    selected = selected,
                                    today = today,
                                    texts = texts,
                                    onSelect = onSelect,
                                    onMonthShown = onMonthShown
                                )
                            }

                            DayPanel(
                                mode = config.calendarMode,
                                offset = config.hijriOffset,
                                selected = selected,
                                today = today,
                                prayerState = prayerState,
                                texts = texts
                            )

                            // As a pushed screen it reaches the screen bottom; as a bottom-bar tab
                            // the Scaffold already keeps it above the navigation bar.
                            Spacer(
                                Modifier
                                    .then(if (onBack != null) Modifier.navigationBarsPadding() else Modifier)
                                    .height(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------- header

@Composable
private fun CalendarHeader(
    mode: CalendarMode?,
    showToday: Boolean,
    onBack: (() -> Unit)?,
    onToday: () -> Unit,
    onModeChange: (CalendarMode) -> Unit
) {
    val onHeader = ExtendedTheme.colors.onHeader
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                // Fixed: the Today pill (a 48dp touch target) must not grow the row when it appears.
                .height(48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_back_arrow),
                        contentDescription = stringResource(R.string.calendar_back),
                        tint = onHeader,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer { scaleX = if (rtl) -1f else 1f }
                    )
                }
                Spacer(Modifier.width(4.dp))
            }

            Text(
                text = stringResource(R.string.calendar_title),
                color = onHeader,
                fontFamily = MainFont,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (onBack == null) 4.dp else 0.dp)
            )

            if (showToday) {
                // Same smoked-glass pill as the main screen's location chip and settings button.
                Surface(
                    onClick = onToday,
                    color = HeaderControlFill,
                    border = BorderStroke(1.dp, HeaderControlHairline),
                    shape = CircleShape
                ) {
                    Text(
                        text = stringResource(R.string.calendar_today),
                        color = onHeader,
                        fontFamily = MainFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                    )
                }
            }
        }

        ModeToggle(
            mode = mode,
            onModeChange = onModeChange,
            modifier = Modifier.padding(top = 12.dp, bottom = 20.dp)
        )
    }
}

@Composable
private fun ModeToggle(
    mode: CalendarMode?,
    onModeChange: (CalendarMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTextColor = rememberHeaderDeepAccentColor()
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = HeaderControlFill,
        border = BorderStroke(1.dp, HeaderControlHairline),
        shape = CircleShape
    ) {
        Row(modifier = Modifier.padding(3.dp)) {
            listOf(
                CalendarMode.HIJRI to R.string.calendar_mode_hijri,
                CalendarMode.GREGORIAN to R.string.calendar_mode_gregorian
            ).forEach { (option, label) ->
                val isOn = option == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(if (isOn) ExtendedTheme.colors.onHeader else Color.Transparent)
                        .semantics { selected = isOn }
                        .clickable(role = Role.Tab) { if (!isOn) onModeChange(option) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(label),
                        color = if (isOn) activeTextColor else ExtendedTheme.colors.onHeader,
                        fontFamily = MainFont,
                        fontSize = 14.sp,
                        fontWeight = if (isOn) FontWeight.SemiBold else FontWeight.Medium,
                        style = tightTextStyle
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------- the month

@Composable
private fun MonthSection(
    mode: CalendarMode,
    offset: Int,
    selected: LocalDate,
    today: LocalDate,
    texts: CalendarTexts,
    onSelect: (LocalDate) -> Unit,
    onMonthShown: (LocalDate, LocalDate) -> Unit
) {
    val firstDayOfWeek = texts.firstDayOfWeek
    val pageCount = MonthBuilder.pageCount(mode)
    val pagerState = rememberPagerState(initialPage = MonthBuilder.pageOf(mode, selected, offset)) { pageCount }
    val scope = rememberCoroutineScope()

    val currentOffset by rememberUpdatedState(offset)
    val currentToday by rememberUpdatedState(today)
    val currentOnMonthShown by rememberUpdatedState(onMonthShown)

    // When a swipe/arrow settles on a month, let the ViewModel move the selection into it.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val month = MonthBuilder.build(mode, page, currentOffset, currentToday, firstDayOfWeek)
            currentOnMonthShown(month.first.date, month.last.date)
        }
    }

    // When the selection moves off the visible month (Today button, midnight, a changed Hijri
    // adjustment), bring its month into view.
    LaunchedEffect(pagerState, selected, offset) {
        val target = MonthBuilder.pageOf(mode, selected, offset)
        if (target != pagerState.currentPage) {
            if (abs(target - pagerState.currentPage) <= 2) pagerState.animateScrollToPage(target)
            else pagerState.scrollToPage(target)
        }
    }

    val shownMonth = remember(pagerState.currentPage, mode, offset, today, firstDayOfWeek) {
        MonthBuilder.build(mode, pagerState.currentPage, offset, today, firstDayOfWeek)
    }

    MonthNavigation(
        title = when (mode) {
            CalendarMode.HIJRI -> texts.hijriMonthTitle(shownMonth.first.hijri)
            CalendarMode.GREGORIAN -> texts.gregorianMonthTitle(shownMonth.first.date)
        },
        subtitle = when (mode) {
            CalendarMode.HIJRI -> texts.gregorianSpan(shownMonth.first, shownMonth.last)
            CalendarMode.GREGORIAN -> texts.hijriSpan(shownMonth.first, shownMonth.last)
        },
        canGoBack = pagerState.currentPage > 0,
        canGoForward = pagerState.currentPage < pageCount - 1,
        onPrevious = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } },
        onNext = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } }
    )

    WeekdayRow(firstDayOfWeek = firstDayOfWeek, texts = texts)

    HorizontalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxWidth()
            .height(CellHeight * 6),
        verticalAlignment = Alignment.Top
    ) { page ->
        val month = remember(page, mode, offset, today, firstDayOfWeek) {
            MonthBuilder.build(mode, page, offset, today, firstDayOfWeek)
        }
        MonthGrid(month = month, selected = selected, texts = texts, onSelect = onSelect)
    }
}

@Composable
private fun MonthNavigation(
    title: String,
    subtitle: String,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MonthArrow(towardsStart = true, enabled = canGoBack, onClick = onPrevious,
            description = stringResource(R.string.calendar_previous_month))

        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = MainFont,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = MainFont,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = tightTextStyle
            )
        }

        MonthArrow(towardsStart = false, enabled = canGoForward, onClick = onNext,
            description = stringResource(R.string.calendar_next_month))
    }
}

/** The app's chevron (ic_settings_navigation_arrow points right), mirrored as needed. */
@Composable
private fun MonthArrow(towardsStart: Boolean, enabled: Boolean, onClick: () -> Unit, description: String) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pointLeft = towardsStart != rtl
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(
            painter = painterResource(R.drawable.ic_settings_navigation_arrow),
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = if (enabled) 0.8f else 0.25f),
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer { scaleX = if (pointLeft) -1f else 1f }
        )
    }
}

@Composable
private fun WeekdayRow(firstDayOfWeek: DayOfWeek, texts: CalendarTexts) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 4.dp)
    ) {
        repeat(7) { i ->
            val day = firstDayOfWeek.plus(i.toLong())
            Text(
                text = texts.weekdayShort(day),
                color = if (day == DayOfWeek.FRIDAY) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = MainFont,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MonthGrid(
    month: CalendarMonth,
    selected: LocalDate,
    texts: CalendarTexts,
    onSelect: (LocalDate) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        month.cells.chunked(7).forEach { week ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CellHeight)
            ) {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        DayCell(
                            day = day,
                            mode = month.mode,
                            isSelected = day.date == selected,
                            texts = texts,
                            onClick = { onSelect(day.date) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: CalendarDay,
    mode: CalendarMode,
    isSelected: Boolean,
    texts: CalendarTexts,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)

    // Big number: the page's calendar. Small number: the other one; its "1" (a new month of the
    // other calendar) is emphasised so the month change is visible inside the grid.
    val (main, other, otherIsFirst) = when (mode) {
        CalendarMode.HIJRI -> Triple(day.hijri.day, day.date.dayOfMonth, day.date.dayOfMonth == 1)
        CalendarMode.GREGORIAN -> Triple(day.date.dayOfMonth, day.hijri.day, day.hijri.day == 1)
    }

    val mainColor = when {
        isSelected -> colors.onSecondary
        day.date.dayOfWeek == DayOfWeek.FRIDAY -> colors.primary
        else -> colors.onBackground
    }
    val otherColor = when {
        isSelected -> colors.onSecondary.copy(alpha = 0.85f)
        otherIsFirst -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val description = texts.withWeekday(day.date, "${texts.hijriDate(day.hijri)}, ${texts.gregorianDate(day.date)}")

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(2.dp)
            .clip(shape)
            .background(if (isSelected) colors.secondary else Color.Transparent)
            .then(
                if (day.isToday && !isSelected) Modifier.border(1.5.dp, colors.primary, shape)
                else Modifier
            )
            .semantics {
                contentDescription = description
                this.selected = isSelected
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = texts.number(main),
                color = mainColor,
                fontFamily = MainFont,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                style = tightTextStyle,
                maxLines = 1
            )
            Text(
                text = texts.number(other),
                color = otherColor,
                fontFamily = MainFont,
                fontSize = 10.sp,
                fontWeight = if (otherIsFirst && !isSelected) FontWeight.Bold else FontWeight.Normal,
                style = tightTextStyle,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (day.occasions.isNotEmpty()) {
            // A corner badge, not a dot under the numbers: the Arabic zero (٠) is itself a dot.
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 7.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) colors.onSecondary else colors.primary)
            )
        }
    }
}

// ------------------------------------------------------------------------------- the day panel

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayPanel(
    mode: CalendarMode,
    offset: Int,
    selected: LocalDate,
    today: LocalDate,
    prayerState: DayPrayerState,
    texts: CalendarTexts
) {
    val hijri = remember(selected, offset) {
        HijriCalendar.toHijri(selected, offset)
    }
    val occasions = remember(hijri) { IslamicOccasions.on(hijri) }
    val hijriText = texts.hijriDate(hijri)
    val gregorianText = texts.gregorianDate(selected)
    val (first, second) = when (mode) {
        CalendarMode.HIJRI -> texts.withWeekday(selected, hijriText) to gregorianText
        CalendarMode.GREGORIAN -> texts.withWeekday(selected, gregorianText) to hijriText
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )

        Text(
            text = first,
            color = MaterialTheme.colorScheme.onBackground,
            fontFamily = MainFont,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 16.dp, start = 4.dp, end = 4.dp)
        )
        Text(
            text = second,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = MainFont,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 2.dp, start = 4.dp, end = 4.dp)
        )

        if (selected == today || occasions.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (selected == today) Chip(stringResource(R.string.calendar_today))
                occasions.forEach { Chip(stringResource(it.titleRes())) }
            }
        }

        Spacer(Modifier.height(14.dp))

        when (prayerState) {
            DayPrayerState.Loading -> Spacer(Modifier.height(56.dp))
            DayPrayerState.NoLocation -> Message(stringResource(R.string.calendar_no_location))
            DayPrayerState.Error -> Message(stringResource(R.string.calendar_prayer_error))
            is DayPrayerState.Ready -> {
                // While a newly tapped day is being calculated (a few ms) the previous day's cards
                // stay, so the layout doesn't jump; the highlight only ever applies to today.
                LocationLine(prayerState.locationName)
                DayPrayerList(
                    date = prayerState.date,
                    times = prayerState.prayerTimes,
                    nextPrayerType = prayerState.nextPrayerType
                )
            }
        }
    }
}

@Composable
private fun Chip(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = MainFont,
            fontSize = 12.sp,
            style = tightTextStyle,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun LocationLine(locationName: String?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_location_pin),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = locationName ?: stringResource(R.string.locating_unknown_string),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = MainFont,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun Message(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = MainFont,
            fontSize = 14.sp,
            modifier = Modifier.padding(16.dp)
        )
    }
}

/** The same seven rows as the main screen, without its azan toggles (those aren't per-date). */
@Composable
private fun DayPrayerList(date: LocalDate, times: PrayerTimes, nextPrayerType: PrayerTypes?) {
    val context = LocalContext.current
    val zuhrName = if (date.dayOfWeek == DayOfWeek.FRIDAY) R.string.jummah_name else R.string.zuhr_name
    val rows = listOf(
        Triple(PrayerTypes.FAJR, R.string.fajr_name, times.fajr),
        Triple(PrayerTypes.SUNRISE, R.string.sunrise_name, times.sunrise),
        Triple(PrayerTypes.ZUHR, zuhrName, times.zuhr),
        Triple(PrayerTypes.ASR, R.string.asr_name, times.asr),
        Triple(PrayerTypes.SUNSET, R.string.sunset_name, times.sunset),
        Triple(PrayerTypes.ISHA, R.string.isha_name, times.isha),
        Triple(PrayerTypes.LAST_THIRD, R.string.last_third_name, times.lastThird)
    )

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { (type, nameRes, time) ->
            DayPrayerCard(
                type = type,
                name = stringResource(nameRes),
                time = formatTime(time, context),
                isActive = nextPrayerType != null && isPrayerCardActive(type, nextPrayerType)
            )
        }
    }
}

/** Visually the main screen's PrayerCard (same shape, colours, icon and type sizes). */
@Composable
private fun DayPrayerCard(type: PrayerTypes, name: String, time: String, isActive: Boolean) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (isActive) colors.onSecondary else colors.onSurface

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .graphicsLayer {
                shadowElevation = if (isActive) 6.dp.toPx() else 0f
                shape = RoundedCornerShape(16.dp)
                clip = true
            },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = if (isActive) colors.secondary else colors.surface),
        // Same as the home row: an outline on the next prayer in dark themes only.
        border = when {
            !isActive -> BorderStroke(1.dp, colors.outlineVariant)
            colors.isDark -> BorderStroke(1.5.dp, colors.primary)
            else -> null
        },
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(getIconForType(type)),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(16.dp))
            Text(
                text = name,
                color = contentColor,
                fontSize = 16.sp,
                fontFamily = MainFont,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = time,
                color = contentColor,
                fontSize = 16.sp,
                fontFamily = MainFont,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/** Reuses the titles of the matching event notifications. */
private fun IslamicOccasion.titleRes(): Int = when (this) {
    IslamicOccasion.MUHARRAM_MONTH -> R.string.muharram_event_title
    IslamicOccasion.TASUA -> R.string.tasua_fasting_title
    IslamicOccasion.ASHURA -> R.string.ashora_fasting_title
    IslamicOccasion.RAJAB_MONTH -> R.string.rajab_event_title
    IslamicOccasion.RAMADAN_MONTH -> R.string.ramadan_event_title
    IslamicOccasion.RAMADAN_LAST_TEN -> R.string.ramadan_last_10_days_event_title
    IslamicOccasion.EID_AL_FITR -> R.string.eid_al_fitr_event_title
    IslamicOccasion.SHAWWAL_FASTING -> R.string.shawwal_fasting_title
    IslamicOccasion.DHU_AL_QADAH_MONTH -> R.string.dhu_al_qadah_event_title
    IslamicOccasion.DHU_AL_HIJJAH_MONTH -> R.string.dhu_al_hijjah_event_title
    IslamicOccasion.DHU_AL_HIJJAH_FIRST_TEN -> R.string.dhu_al_hijjah_first_10_days_event_title
    IslamicOccasion.ARAFAH -> R.string.arfa_fasting_title
    IslamicOccasion.EID_AL_ADHA -> R.string.eid_al_adha_event_title
    IslamicOccasion.WHITE_DAYS -> R.string.white_days_fasting_title
}
