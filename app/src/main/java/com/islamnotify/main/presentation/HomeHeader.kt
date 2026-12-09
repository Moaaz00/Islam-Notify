package com.islamnotify.main.presentation

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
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
import com.islamnotify.R
import com.islamnotify.prayer_times.domain.model.CountDownDataModel
import com.islamnotify.ui.theme.ExtendedTheme
import java.text.DecimalFormatSymbols

/** Each line box is exactly its line height, with the glyphs centred in it. */
private val HeroLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None
)

private val HeroNameStyle = TextStyle(
    fontFamily = HeroFont,
    fontWeight = FontWeight.Medium,
    fontSize = 16.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.15.sp,
    textAlign = TextAlign.Center,
    lineHeightStyle = HeroLineHeightStyle
)

private val HeroTimeStyle = TextStyle(
    fontFamily = HeroFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 45.sp,
    lineHeight = 52.sp,
    letterSpacing = (-0.25).sp,
    textAlign = TextAlign.Center,
    lineHeightStyle = HeroLineHeightStyle
)

private val HeroCountdownStyle = TextStyle(
    fontFamily = HeroFont,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.25.sp,
    lineHeightStyle = HeroLineHeightStyle
)

private val ChipTextStyle = TextStyle(
    fontFamily = MainFont,
    fontWeight = FontWeight.Medium,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.1.sp,
    lineHeightStyle = HeroLineHeightStyle
)

/** Fill and hairline shared by the location chip and the settings button. */
private val ControlFill = Color.Black.copy(alpha = 0.16f)
private val ControlHairline = Color.White.copy(alpha = 0.18f)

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

/**
 * The home screen's header: the theme gradient and the mosque silhouette behind the status bar
 * and the header, the location chip and the settings button, and the next prayer's name, time and
 * countdown, centred on the screen.
 *
 * Spacing below the status bar: 8 dp, top row 48 dp, 12 dp, name 20, time 52, 2 dp, countdown 20,
 * 28 dp to the list (190 dp at the default font size). Line heights are in sp, so the header
 * grows with the font size instead of clipping.
 *
 * @param showCountdown false when there is no next prayer to count down to; the line keeps its
 *   height so the header doesn't jump.
 */
@Composable
fun HomeHeader(
    locationName: String,
    nextPrayerName: String,
    nextPrayerTime: String,
    countDown: CountDownDataModel,
    showCountdown: Boolean,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = ExtendedTheme.colors
    val themeStops = colors.backgroundGradient
    val brush = remember(themeStops) {
        val stops = HeaderColors.gradientStops(themeStops.map { it.toArgb() })
        Brush.verticalGradient(*stops.map { (position, argb) -> position to Color(argb) }.toTypedArray())
    }
    val countdownAlpha = remember(themeStops, colors.onHeader, colors.bg_alpha) {
        HeaderColors.countdownAlpha(
            themeStops = themeStops.map { it.toArgb() },
            onHeader = colors.onHeader.toArgb(),
            silhouetteAlpha = colors.bg_alpha
        )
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
                locationName = locationName,
                contentColor = colors.onHeader,
                onSettingsClick = onSettingsClick
            )
            HeroLines(
                name = nextPrayerName,
                time = time,
                countDown = countDown,
                showCountdown = showCountdown,
                color = colors.onHeader,
                countdownAlpha = countdownAlpha
            )
        }
    }
}

@Composable
private fun HeaderTopRow(
    locationName: String,
    contentColor: Color,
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
        if (locationName.isNotEmpty()) {
            // Takes what the settings button leaves; a long name ends in "…" instead of pushing it.
            LocationChip(
                name = locationName,
                contentColor = contentColor,
                modifier = Modifier.weight(1f, fill = false)
            )
        } else {
            Spacer(Modifier.width(TouchSize))
        }
        SettingsButton(contentColor = contentColor, onClick = onSettingsClick)
    }
}

@Composable
private fun LocationChip(
    name: String,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.padding(TouchMargin)) {
        Row(
            modifier = Modifier
                .heightIn(min = ControlSize)
                .clip(CircleShape)
                .background(ControlFill)
                .border(1.dp, ControlHairline, CircleShape)
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_location_pin),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = name,
                color = contentColor,
                style = ChipTextStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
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
                .background(ControlFill)
                .border(1.dp, ControlHairline, CircleShape)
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
    color: Color,
    countdownAlpha: Float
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
        Spacer(modifier = Modifier.height(2.dp))
        if (showCountdown) {
            CountdownLine(
                countDown = countDown,
                color = color.copy(alpha = countdownAlpha)
            )
        } else {
            val lineHeight = with(LocalDensity.current) { HeroCountdownStyle.lineHeight.toDp() }
            Spacer(modifier = Modifier.height(lineHeight))
        }
    }
}

/**
 * "in 3:23:50" in the app language's digits. Readex's digits have different widths and the font
 * has no tabular figures, so the clock is drawn with every digit centred in a cell as wide as the
 * widest digit: the line stays still while the seconds change. TalkBack reads a spoken duration
 * ("in 3 hours, 23 minutes") instead of the digits.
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
    val clock = CountdownFormat.clock(countDown.hours, countDown.minutes, countDown.seconds, zeroDigit)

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
        SteadyClock(text = clock, zeroDigit = zeroDigit, style = HeroCountdownStyle, color = color)
        if (after.isNotEmpty()) {
            Text(text = after, color = color, style = HeroCountdownStyle, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Draws [text] (digits whose zero is [zeroDigit], and ':') left to right in every language, like
 * the numbers in a sentence: each digit centred in a fixed cell, ':' at its own width. The glyphs
 * are measured once per style, density and digit set, not on every tick.
 */
@Composable
private fun SteadyClock(
    text: String,
    zeroDigit: Char,
    style: TextStyle,
    color: Color
) {
    val textMeasurer = rememberTextMeasurer()
    val glyphs = remember(textMeasurer, style, zeroDigit) {
        (CountdownFormat.digits(zeroDigit) + ':').associateWith { char ->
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
    val cellWidths = text.map { char -> if (char == ':') glyphs.getValue(char).size.width else digitCell }

    val density = LocalDensity.current
    val width = with(density) { cellWidths.sum().toDp() }
    val height = with(density) { lineHeight.toDp() }

    Spacer(
        modifier = Modifier
            .size(width = width, height = height)
            .drawBehind {
                var x = 0f
                text.forEachIndexed { index, char ->
                    val glyph = glyphs.getValue(char)
                    val cell = cellWidths[index]
                    drawText(
                        textLayoutResult = glyph,
                        color = color,
                        topLeft = Offset(x + (cell - glyph.size.width) / 2f, 0f)
                    )
                    x += cell
                }
            }
    )
}

private fun CountdownFormat.SpokenUnit.toMeasureUnit(): MeasureUnit = when (this) {
    CountdownFormat.SpokenUnit.HOUR -> MeasureUnit.HOUR
    CountdownFormat.SpokenUnit.MINUTE -> MeasureUnit.MINUTE
    CountdownFormat.SpokenUnit.SECOND -> MeasureUnit.SECOND
}
