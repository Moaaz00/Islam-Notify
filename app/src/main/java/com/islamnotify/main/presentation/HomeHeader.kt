package com.islamnotify.main.presentation

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.text.BidiFormatter
import com.islamnotify.R
import com.islamnotify.location.domain.model.LocationMode
import com.islamnotify.location.presentation.label
import com.islamnotify.prayer_times.domain.model.CountDownDataModel
import com.islamnotify.ui.theme.ExtendedTheme
import java.text.DecimalFormatSymbols

/** Each line box is exactly its line height, with the glyphs centred in it. */
private val HeroLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

private val HeroNameStyle = TextStyle(
    fontFamily = MainFont,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 18.sp,
    textAlign = TextAlign.Center,
    lineHeightStyle = HeroLineHeightStyle
)

private val HeroTimeStyle = TextStyle(
    fontFamily = MainFont,
    fontWeight = FontWeight.Bold,
    fontSize = 48.sp,
    lineHeight = 56.sp,
    textAlign = TextAlign.Center,
    lineHeightStyle = HeroLineHeightStyle
)

private val HeroCountdownStyle = TextStyle(
    fontFamily = MainFont,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 18.sp,
    lineHeightStyle = HeroLineHeightStyle
)

private val StateTitleStyle = TextStyle(
    fontFamily = HeroFont,
    fontWeight = FontWeight.Medium,
    fontSize = 18.sp,
    lineHeight = 24.sp,
    textAlign = TextAlign.Center,
    lineHeightStyle = HeroLineHeightStyle
)

private val StateBodyStyle = TextStyle(
    fontFamily = HeroFont,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    textAlign = TextAlign.Center,
    lineHeightStyle = HeroLineHeightStyle
)

private val StateButtonTextStyle = TextStyle(
    fontFamily = HeroFont,
    fontWeight = FontWeight.Medium,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    lineHeightStyle = HeroLineHeightStyle
)

private const val StateBodyAlpha = 0.88f
private const val SecondaryOutlineAlpha = 0.7f

private val ChipTextStyle = TextStyle(
    fontFamily = MainFont,
    fontWeight = FontWeight.Medium,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.1.sp,
    lineHeightStyle = HeroLineHeightStyle
)

/** Fill and hairline shared by header controls on Home and Calendar. */
internal val HeaderControlFill = Color.Black.copy(alpha = HeaderColors.CONTROL_FILL_ALPHA)
internal val HeaderControlHairline = Color.White.copy(alpha = HeaderColors.CONTROL_HAIRLINE_ALPHA)

/** The controls are drawn 36 dp tall inside 48 dp touch areas, 16 dp from the screen edges. */
private val ControlSize = 36.dp
private val TouchSize = 48.dp
private val TouchMargin = (TouchSize - ControlSize) / 2
private val ScreenEdge = 16.dp

/**
 * The theme's colour at the header's bottom edge. The screen below the header uses it, so the
 * corners beside the list's rounded top look the same as before the header got shorter.
 */
@Composable
internal fun rememberHeaderEndColor(): Color {
    val themeStops = ExtendedTheme.colors.backgroundGradient
    return remember(themeStops) { Color(HeaderColors.endColor(themeStops.map { it.toArgb() })) }
}

/** Deep theme colour for high-contrast labels on `onHeader` pills and buttons (Home and Calendar). */
@Composable
internal fun rememberHeaderDeepAccentColor(): Color {
    val themeStops = ExtendedTheme.colors.backgroundGradient
    return remember(themeStops) { Color(HeaderColors.deepAccentColor(themeStops.map { it.toArgb() })) }
}

/**
 * The home screen's header: the theme gradient and the mosque silhouette behind the status bar
 * and the header, the location chip and the settings button, and the next prayer's name, time and
 * countdown, centred on the screen.
 *
 * Spacing below the status bar: 8 dp, top row 48 dp, 12 dp, name 18, 2 dp, time 56, 4 dp,
 * countdown 18, 28 dp to the list (194 dp at the default font size). Line heights are in sp, so
 * the header grows with the font size instead of clipping.
 *
 * The location chip opens [onLocationChipClick] (the location sheet).
 *
 * While there are no prayer times, [hero] replaces those three lines with what is happening and
 * the ways forward: [onUseMyLocation] (allow access, turn location on, find it again) or [onRetry]
 * (load the times again) for the problem shown, and
 * [onChooseCity].
 *
 * @param showCountdown false when there is no next prayer to count down to; the line keeps its
 *   height so the header doesn't jump.
 */
@Composable
internal fun HomeHeader(
    chip: HeaderChip,
    onLocationChipClick: () -> Unit,
    hero: HeaderHero,
    nextPrayerName: String,
    nextPrayerTime: String,
    countDown: CountDownDataModel,
    showCountdown: Boolean,
    onSettingsClick: () -> Unit,
    onQiblaClick: () -> Unit = {},
    onUseMyLocation: () -> Unit,
    onRetry: () -> Unit,
    onChooseCity: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ExtendedTheme.colors
    val themeStops = colors.backgroundGradient
    val brush = remember(themeStops) {
        val stops = HeaderColors.gradientStops(themeStops.map { it.toArgb() })
        Brush.verticalGradient(*stops.map { (position, argb) -> position to Color(argb) }.toTypedArray())
    }
    // The header recomposes every second with the countdown; the time only changes with the prayer.
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val time = remember(nextPrayerTime, context, configuration) { formatTime(nextPrayerTime, context) }

    // The gradient spans the box, status bar included, so it ends exactly at the header's bottom.
    Box(modifier = modifier.background(brush)) {
        // Fitted inside the whole box and bottom-aligned: scaled down on short or wide screens,
        // never cropped, and it no longer sets a minimum height for the header.
        Image(
            painter = painterResource(id = R.drawable.bg_mosque_vector),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            alignment = Alignment.BottomCenter,
            contentScale = ContentScale.Fit,
            alpha = colors.bg_alpha
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp)
        ) {
            HeaderTopRow(
                chip = chip,
                onLocationChipClick = onLocationChipClick,
                contentColor = colors.onHeader,
                onQiblaClick = onQiblaClick,
                onSettingsClick = onSettingsClick
            )
            when (hero) {
                HeaderHero.NextPrayer -> HeroLines(
                    name = nextPrayerName,
                    time = time,
                    countDown = countDown,
                    showCountdown = showCountdown,
                    color = colors.onHeader
                )

                HeaderHero.Finding -> StateHero(
                    title = stringResource(R.string.home_finding_location),
                    body = null,
                    primary = null,
                    onChooseCity = onChooseCity
                )

                is HeaderHero.Problem -> {
                    val action = hero.problem.action
                    StateHero(
                        title = stringResource(hero.problem.titleRes()),
                        body = hero.problem.body(),
                        primary = StateButton(
                            label = stringResource(action.labelRes()),
                            icon = when (action) {
                                HeaderAction.ALLOW_LOCATION,
                                HeaderAction.TURN_ON_LOCATION -> painterResource(R.drawable.ic_my_location)

                                HeaderAction.OPEN_SETTINGS -> painterResource(R.drawable.ic_settings)
                                HeaderAction.FIND_AGAIN,
                                HeaderAction.TRY_AGAIN -> rememberVectorPainter(Icons.Filled.Refresh)
                            },
                            onClick = if (action.usesMyLocation) onUseMyLocation else onRetry
                        ),
                        onChooseCity = onChooseCity
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderTopRow(
    chip: HeaderChip,
    onLocationChipClick: () -> Unit,
    contentColor: Color,
    onQiblaClick: () -> Unit,
    onSettingsClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TouchSize)
            .padding(horizontal = ScreenEdge - TouchMargin),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (chip is HeaderChip.None) {
            Spacer(Modifier.width(TouchSize))
        } else {
            // Takes what the Qibla and settings buttons leave; a long name ends in "…".
            LocationChip(
                chip = chip,
                onClick = onLocationChipClick,
                contentColor = contentColor,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            QiblaButton(contentColor = contentColor, onClick = onQiblaClick)
            SettingsButton(contentColor = contentColor, onClick = onSettingsClick)
        }
    }
}

@Composable
private fun QiblaButton(
    contentColor: Color,
    onClick: () -> Unit
) {
    val label = stringResource(R.string.qibla_title)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(TouchSize)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(ControlSize)
                .clip(CircleShape)
                .background(HeaderControlFill)
                .border(1.dp, HeaderControlHairline, CircleShape)
                .indication(interactionSource, ripple(color = contentColor)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_qibla),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * The place with its mode's icon (pin: automatic, buildings: chosen city) and "· not updated"
 * when it applies, or "Locating…" with a spinner. A chevron shows it can be tapped (none while
 * locating, though it can still be tapped); TalkBack reads one description for the whole chip.
 */
@Composable
private fun LocationChip(
    chip: HeaderChip,
    onClick: () -> Unit,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val place = chip as? HeaderChip.Place
    val name = when (chip) {
        is HeaderChip.Place -> remember(chip.location, context, configuration) {
            chip.location.label(context, withCountry = false)
        }
        else -> stringResource(R.string.locating_string)
    }
    val description = when {
        place == null -> name
        place.notUpdated -> stringResource(R.string.home_location_chip_description_not_updated, name)
        else -> stringResource(R.string.home_location_chip_description, name)
    }
    val changeLabel = stringResource(R.string.home_location_change)
    val interactionSource = remember { MutableInteractionSource() }
    val showChevron = place != null

    Box(
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = changeLabel,
                onClick = onClick
            )
            // Replaces the texts inside with one description; the click and role above stay.
            .clearAndSetSemantics { contentDescription = description }
            .padding(TouchMargin)
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = ControlSize)
                .clip(CircleShape)
                .background(HeaderControlFill)
                .border(1.dp, HeaderControlHairline, CircleShape)
                .indication(interactionSource, ripple(color = contentColor))
                .padding(start = 10.dp, end = if (showChevron) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (place == null) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = contentColor,
                    trackColor = contentColor.copy(alpha = SpinnerTrackAlpha),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    painter = painterResource(place.location.mode.chipIcon()),
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = name,
                color = contentColor,
                style = ChipTextStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (place?.notUpdated == true) {
                // Never cut: a long name gives way first.
                Text(
                    text = "\u00A0" + stringResource(R.string.home_location_not_updated),
                    color = contentColor.copy(alpha = NotUpdatedAlpha),
                    style = ChipTextStyle.copy(fontWeight = FontWeight.Normal),
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (showChevron) {
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private const val SpinnerTrackAlpha = 0.35f
private const val NotUpdatedAlpha = 0.75f

@DrawableRes
private fun LocationMode.chipIcon(): Int = when (this) {
    LocationMode.AUTOMATIC -> R.drawable.ic_location_pin
    LocationMode.CHOSEN_CITY -> R.drawable.ic_location_city
}

@Composable
private fun SettingsButton(
    contentColor: Color,
    onClick: () -> Unit
) {
    val label = stringResource(R.string.settings_screen_title)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(TouchSize)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(ControlSize)
                .clip(CircleShape)
                .background(HeaderControlFill)
                .border(1.dp, HeaderControlHairline, CircleShape)
                .indication(interactionSource, ripple(color = contentColor)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_settings),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun HeroLines(
    name: String,
    time: String,
    countDown: CountDownDataModel,
    showCountdown: Boolean,
    color: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 28.dp)
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = name,
            color = color,
            style = HeroNameStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ScreenEdge)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = time,
            color = color,
            style = HeroTimeStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ScreenEdge)
        )
        Spacer(modifier = Modifier.height(4.dp))
        if (showCountdown) {
            CountdownLine(
                countDown = countDown,
                color = color
            )
        } else {
            val lineHeight = with(LocalDensity.current) { HeroCountdownStyle.lineHeight.toDp() }
            Spacer(modifier = Modifier.height(lineHeight))
        }
    }
}

private class StateButton(val label: String, val icon: Painter, val onClick: () -> Unit)

@StringRes
private fun HeaderProblem.titleRes(): Int = when (this) {
    HeaderProblem.CALCULATION_FAILED -> R.string.home_calculation_failed_title
    else -> R.string.home_set_location_title
}

@Composable
private fun HeaderProblem.body(): String = when (this) {
    HeaderProblem.LOCATION_NOT_ALLOWED -> stringResource(R.string.home_location_not_allowed)
    HeaderProblem.LOCATION_BLOCKED -> {
        // The app's name is Latin in every language: isolated, so the Arabic full stop stays put.
        val locale = LocalConfiguration.current.locales[0]
        val appName = BidiFormatter.getInstance(locale).unicodeWrap(stringResource(R.string.app_name))
        stringResource(R.string.home_location_blocked, appName)
    }
    HeaderProblem.LOCATION_OFF -> stringResource(R.string.home_location_off)
    HeaderProblem.NO_POSITION -> stringResource(R.string.home_no_position)
    HeaderProblem.CALCULATION_FAILED -> stringResource(R.string.home_calculation_failed)
}

@StringRes
private fun HeaderAction.labelRes(): Int = when (this) {
    HeaderAction.ALLOW_LOCATION -> R.string.home_allow_location
    HeaderAction.OPEN_SETTINGS -> R.string.home_open_settings
    HeaderAction.TURN_ON_LOCATION -> R.string.home_turn_on_location
    HeaderAction.FIND_AGAIN, HeaderAction.TRY_AGAIN -> R.string.home_try_again
}

/**
 * The hero while there are no prayer times: a title, an optional explanation, the [primary]
 * button filled when there is one, and Choose a city outlined. The buttons wrap onto a second line
 * when they don't fit side by side (long translations, large fonts).
 */
@Composable
private fun StateHero(
    title: String,
    body: String?,
    primary: StateButton?,
    onChooseCity: () -> Unit
) {
    val colors = ExtendedTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            color = colors.onHeader,
            style = StateTitleStyle,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { heading() }
        )
        if (body != null) {
            Text(
                text = body,
                color = colors.onHeader.copy(alpha = StateBodyAlpha),
                style = StateBodyStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            )
        }
        FlowRow(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            if (primary != null) {
                // Filled in the header's text colour, with the label in the theme's deep colour.
                Button(
                    onClick = primary.onClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.onHeader,
                        contentColor = rememberHeaderDeepAccentColor()
                    ),
                    contentPadding = StateButtonPadding
                ) {
                    StateButtonContent(icon = primary.icon, label = primary.label)
                }
            }
            OutlinedButton(
                onClick = onChooseCity,
                shape = CircleShape,
                border = BorderStroke(1.dp, colors.onHeader.copy(alpha = SecondaryOutlineAlpha)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onHeader),
                contentPadding = StateButtonPadding
            ) {
                StateButtonContent(
                    icon = rememberVectorPainter(Icons.Filled.Search),
                    label = stringResource(R.string.home_choose_city)
                )
            }
        }
    }
}

private val StateButtonPadding = PaddingValues(horizontal = 16.dp)

@Composable
private fun StateButtonContent(icon: Painter, label: String) {
    Icon(painter = icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(modifier = Modifier.width(6.dp))
    Text(text = label, style = StateButtonTextStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * "in 2h 14m 38s" / "بعد ٢س ١٤د ٣٨ث" in the app language's digits, omitting zero hours ("in 14m 38s").
 * Readex's digits have different widths and the font has no tabular figures, so each number's digits
 * are drawn in fixed cells while the surrounding Row keeps natural LTR/RTL unit ordering. TalkBack
 * reads a spoken duration ("in 2 hours, 14 minutes") instead of the abbreviations.
 */
@Composable
private fun CountdownLine(
    countDown: CountDownDataModel,
    color: Color
) {
    val locale = LocalConfiguration.current.locales[0]
    val zeroDigit = remember(locale) { DecimalFormatSymbols.getInstance(locale).zeroDigit }
    val template = stringResource(R.string.home_countdown_in)
    val (before, after) = remember(template) { CountdownFormat.splitTemplate(template) }
    val hourSymbol = stringResource(R.string.remaining_hour_symbol)
    val minuteSymbol = stringResource(R.string.remaining_minutes_symbol)
    val secondSymbol = stringResource(R.string.remaining_seconds_symbol)
    val parts = CountdownFormat.hmsParts(
        hours = countDown.hours,
        minutes = countDown.minutes,
        seconds = countDown.seconds,
        hourSymbol = hourSymbol,
        minuteSymbol = minuteSymbol,
        secondSymbol = secondSymbol,
        zeroDigit = zeroDigit
    )

    val measureFormat = remember(locale) {
        MeasureFormat.getInstance(ULocale.forLocale(locale), MeasureFormat.FormatWidth.WIDE)
    }
    val spokenParts = CountdownFormat.spokenParts(countDown.hours, countDown.minutes, countDown.seconds)
    val spoken = remember(measureFormat, spokenParts) {
        measureFormat.formatMeasures(*spokenParts.map { (unit, value) -> Measure(value, unit.toMeasureUnit()) }.toTypedArray())
    }
    val description = stringResource(R.string.home_countdown_in, spoken)

    Row(
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.Top
    ) {
        if (before.isNotEmpty()) {
            Text(text = before, color = color, style = HeroCountdownStyle, maxLines = 1, softWrap = false)
        }
        parts.forEachIndexed { index, part ->
            SteadyDigits(text = part.digits, zeroDigit = zeroDigit, style = HeroCountdownStyle, color = color)
            val suffix = if (index < parts.lastIndex) "${part.symbol}\u00A0" else part.symbol
            Text(text = suffix, color = color, style = HeroCountdownStyle, maxLines = 1, softWrap = false)
        }
        if (after.isNotEmpty()) {
            Text(text = after, color = color, style = HeroCountdownStyle, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Draws [text] (digits whose zero is [zeroDigit]) left to right in every language, like numbers
 * inside a sentence: each digit centred in a fixed cell as wide as the widest digit. The glyphs
 * are measured once per style, density and digit set, not on every tick.
 */
@Composable
private fun SteadyDigits(
    text: String,
    zeroDigit: Char,
    style: TextStyle,
    color: Color
) {
    val textMeasurer = rememberTextMeasurer()
    val glyphs = remember(textMeasurer, style, zeroDigit) {
        CountdownFormat.digits(zeroDigit).associateWith { char ->
            textMeasurer.measure(
                text = char.toString(),
                style = style,
                softWrap = false,
                maxLines = 1,
                layoutDirection = LayoutDirection.Ltr
            )
        }
    }
    val digitCell = remember(glyphs, zeroDigit) {
        CountdownFormat.digits(zeroDigit).maxOf { glyphs.getValue(it).size.width }
    }
    val lineHeight = remember(glyphs) { glyphs.values.maxOf { it.size.height } }

    val density = LocalDensity.current
    val width = with(density) { (digitCell * text.length).toDp() }
    val height = with(density) { lineHeight.toDp() }

    Spacer(
        modifier = Modifier
            .size(width = width, height = height)
            .drawBehind {
                var x = 0f
                text.forEach { char ->
                    val glyph = glyphs.getValue(char)
                    drawText(
                        textLayoutResult = glyph,
                        color = color,
                        topLeft = Offset(x + (digitCell - glyph.size.width) / 2f, 0f)
                    )
                    x += digitCell
                }
            }
    )
}

private fun CountdownFormat.SpokenUnit.toMeasureUnit(): MeasureUnit = when (this) {
    CountdownFormat.SpokenUnit.HOUR -> MeasureUnit.HOUR
    CountdownFormat.SpokenUnit.MINUTE -> MeasureUnit.MINUTE
    CountdownFormat.SpokenUnit.SECOND -> MeasureUnit.SECOND
}
