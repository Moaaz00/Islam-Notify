package com.islamnotify.common.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont

/**
 * Shared keyboard time input (hour, minute, optional AM/PM) replacing Material3's TimeInput,
 * whose internal IME Done action does not clear focus or dismiss the keyboard. Pressing OK/Done
 * on the keyboard or tapping outside calls [onDone], cleanly normalizing digits and hiding the IME.
 */
@Composable
fun TimeKeyboardInput(
    hour24: Int,
    minute: Int,
    is24Hour: Boolean,
    onTime: (Int, Int) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    fun displayHour(h24: Int): Int = displayTimeHour(h24, is24Hour)
    fun formatTwo(n: Int): String = n.toString().padStart(2, '0')
    fun to24(dispHour: Int, isPm: Boolean): Int = toHour24(dispHour, isPm, is24Hour)

    var isPm by remember(hour24) { mutableStateOf(hour24 >= 12) }
    var hourFocused by remember { mutableStateOf(false) }
    var minuteFocused by remember { mutableStateOf(false) }
    var hourField by remember { mutableStateOf(TextFieldValue(formatTwo(displayHour(hour24)))) }
    var minuteField by remember { mutableStateOf(TextFieldValue(formatTwo(minute))) }
    val minuteFocus = remember { FocusRequester() }

    LaunchedEffect(hour24, is24Hour) {
        if (!hourFocused) hourField = TextFieldValue(formatTwo(displayHour(hour24)))
        isPm = hour24 >= 12
    }
    LaunchedEffect(minute) {
        if (!minuteFocused) minuteField = TextFieldValue(formatTwo(minute))
    }
    // Select all digits on the frame after focus arrives so pointer-up cursor placement doesn't undo it.
    LaunchedEffect(hourFocused) {
        if (hourFocused) hourField = hourField.copy(selection = TextRange(0, hourField.text.length))
    }
    LaunchedEffect(minuteFocused) {
        if (minuteFocused) minuteField = minuteField.copy(selection = TextRange(0, minuteField.text.length))
    }

    fun resolvedHour24(pm: Boolean = isPm): Int {
        val parsedHour = hourField.text.toIntOrNull()
        return if (parsedHour != null) {
            val clamped = if (is24Hour) parsedHour.coerceIn(0, 23) else parsedHour.coerceIn(1, 12)
            to24(clamped, pm)
        } else {
            to24(displayHour(hour24), pm)
        }
    }

    fun resolvedMinute(): Int = minuteField.text.toIntOrNull()?.coerceIn(0, 59) ?: minute

    fun commitHour() {
        val finalHour24 = resolvedHour24()
        hourField = TextFieldValue(formatTwo(displayHour(finalHour24)))
        onTime(finalHour24, resolvedMinute())
    }

    fun commitMinute() {
        val parsedMinute = resolvedMinute()
        minuteField = TextFieldValue(formatTwo(parsedMinute))
        onTime(resolvedHour24(), parsedMinute)
    }

    fun commitBoth() {
        val finalHour24 = resolvedHour24()
        val parsedMinute = resolvedMinute()
        hourField = TextFieldValue(formatTwo(displayHour(finalHour24)))
        minuteField = TextFieldValue(formatTwo(parsedMinute))
        onTime(finalHour24, parsedMinute)
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        unfocusedContainerColor = MaterialTheme.colorScheme.background,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        cursorColor = MaterialTheme.colorScheme.primary
    )
    val digitStyle = TextStyle(
        fontFamily = MainFont,
        fontSize = 32.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center
    )

    // Clock time always reads HH : MM left-to-right even in RTL locales.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.Center,
            modifier = modifier.padding(top = 6.dp, bottom = 4.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                OutlinedTextField(
                    value = hourField,
                    onValueChange = { next ->
                        val maxH = if (is24Hour) 23 else 12
                        val digits = acceptTimeDigits(next.text, maxH, allowDoubleZero = is24Hour)
                            ?: return@OutlinedTextField
                        val textChanged = digits != hourField.text
                        val v = digits.toIntOrNull()
                        hourField = next.copy(
                            text = digits,
                            selection = if (textChanged) TextRange(digits.length) else next.selection
                        )
                        if (textChanged) {
                            if (v != null && (is24Hour || v >= 1)) {
                                onTime(to24(v, isPm), resolvedMinute())
                            }
                            if (digits.length == 2 && v != null && (is24Hour || v in 1..12)) {
                                minuteFocus.requestFocus()
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = digitStyle,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { minuteFocus.requestFocus() },
                        onDone = { commitBoth(); onDone() }
                    ),
                    modifier = Modifier
                        .width(80.dp)
                        .onFocusChanged { state ->
                            val wasFocused = hourFocused
                            hourFocused = state.isFocused
                            if (!state.isFocused && wasFocused) commitHour()
                        }
                )
                Text(
                    stringResource(R.string.alarm_hour),
                    fontFamily = MainFont,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Text(
                ":",
                fontFamily = MainFont,
                fontSize = 32.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 14.dp)
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                OutlinedTextField(
                    value = minuteField,
                    onValueChange = { next ->
                        val digits = acceptTimeDigits(next.text, 59) ?: return@OutlinedTextField
                        val textChanged = digits != minuteField.text
                        val v = digits.toIntOrNull()
                        minuteField = next.copy(
                            text = digits,
                            selection = if (textChanged) TextRange(digits.length) else next.selection
                        )
                        if (textChanged && v != null) onTime(resolvedHour24(), v)
                    },
                    singleLine = true,
                    textStyle = digitStyle,
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { commitBoth(); onDone() }
                    ),
                    modifier = Modifier
                        .width(80.dp)
                        .focusRequester(minuteFocus)
                        .onFocusChanged { state ->
                            val wasFocused = minuteFocused
                            minuteFocused = state.isFocused
                            if (!state.isFocused && wasFocused) commitMinute()
                        }
                )
                Text(
                    stringResource(R.string.alarm_minute),
                    fontFamily = MainFont,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            if (!is24Hour) {
                Spacer(Modifier.width(8.dp))
                val periodShape = RoundedCornerShape(10.dp)
                Column(
                    modifier = Modifier
                        .width(50.dp)
                        .height(72.dp)
                        .clip(periodShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, periodShape)
                ) {
                    PeriodButton(
                        label = stringResource(R.string.alarm_am),
                        selected = !isPm,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onClick = {
                            isPm = false
                            val h = resolvedHour24(pm = false)
                            val m = resolvedMinute()
                            hourField = TextFieldValue(formatTwo(displayHour(h)))
                            minuteField = TextFieldValue(formatTwo(m))
                            onTime(h, m)
                            onDone()
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    PeriodButton(
                        label = stringResource(R.string.alarm_pm),
                        selected = isPm,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onClick = {
                            isPm = true
                            val h = resolvedHour24(pm = true)
                            val m = resolvedMinute()
                            hourField = TextFieldValue(formatTwo(displayHour(h)))
                            minuteField = TextFieldValue(formatTwo(m))
                            onTime(h, m)
                            onDone()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = MainFont,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

internal fun displayTimeHour(hour24: Int, is24Hour: Boolean): Int = when {
    is24Hour -> hour24.coerceIn(0, 23)
    hour24 % 12 == 0 -> 12
    else -> hour24 % 12
}

internal fun toHour24(displayHour: Int, isPm: Boolean, is24Hour: Boolean): Int = when {
    is24Hour -> displayHour.coerceIn(0, 23)
    isPm -> if (displayHour == 12) 12 else (displayHour.coerceIn(1, 11) + 12)
    else -> if (displayHour == 12) 0 else displayHour.coerceIn(1, 11)
}

internal fun extractAsciiDigits(raw: String): String = buildString {
    for (ch in raw) {
        if (ch in '0'..'9') {
            append(ch)
        } else if (ch.isDigit()) {
            val n = Character.getNumericValue(ch)
            if (n in 0..9) append(('0'.code + n).toChar())
        }
    }
}

/**
 * Accepts 0..2 digits up to [max]. If the user types a 3rd digit (e.g. cursor was at the end
 * of "04" and they pressed '5'), shifts to the trailing digits ("45" > 12 -> "5") so typing
 * always works without forcing Backspace first. When [allowDoubleZero] is false (12-hour hour
 * field), `"00"` is rejected while a single leading `"0"` remains allowed so `"07"` can be typed.
 */
internal fun acceptTimeDigits(raw: String, max: Int, allowDoubleZero: Boolean = true): String? {
    fun isValidPair(pair: String): Boolean {
        val v = pair.toIntOrNull() ?: return false
        if (v > max) return false
        if (!allowDoubleZero && pair.length == 2 && v == 0) return false
        return true
    }

    val all = extractAsciiDigits(raw)
    if (all.isEmpty()) return ""
    if (all.length <= 2) return if (isValidPair(all)) all else null

    val tail2 = all.takeLast(2)
    if (isValidPair(tail2)) return tail2
    val tail1 = all.takeLast(1)
    return if (isValidPair(tail1)) tail1 else null
}
