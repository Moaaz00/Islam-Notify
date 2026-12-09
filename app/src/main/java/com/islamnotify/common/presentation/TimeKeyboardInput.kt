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
    fun displayHour(h24: Int): Int = when {
        is24Hour -> h24
        h24 % 12 == 0 -> 12
        else -> h24 % 12
    }
    fun formatTwo(n: Int): String = n.toString().padStart(2, '0')
    fun to24(dispHour: Int, isPm: Boolean): Int = when {
        is24Hour -> dispHour.coerceIn(0, 23)
        isPm -> if (dispHour == 12) 12 else (dispHour.coerceIn(1, 11) + 12)
        else -> if (dispHour == 12) 0 else dispHour.coerceIn(1, 11)
    }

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

    fun commitFields() {
        val parsedHour = hourField.text.toIntOrNull()
        val finalHour24 = if (parsedHour != null) {
            val clamped = if (is24Hour) parsedHour.coerceIn(0, 23) else parsedHour.coerceIn(1, 12)
            to24(clamped, isPm)
        } else {
            hour24
        }
        val parsedMinute = minuteField.text.toIntOrNull()?.coerceIn(0, 59) ?: minute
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
                        val digits = next.text.filter(Char::isDigit).take(2)
                        val v = digits.toIntOrNull()
                        val maxH = if (is24Hour) 23 else 12
                        if (digits.isEmpty() || (v != null && v <= maxH)) {
                            hourField = next.copy(text = digits, selection = TextRange(digits.length))
                            if (v != null && (is24Hour || v >= 1)) {
                                onTime(to24(v, isPm), minute)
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
                        onDone = { commitFields(); onDone() }
                    ),
                    modifier = Modifier
                        .width(86.dp)
                        .onFocusChanged { state ->
                            hourFocused = state.isFocused
                            if (state.isFocused) {
                                hourField = hourField.copy(selection = TextRange(0, hourField.text.length))
                            } else {
                                commitFields()
                            }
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
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp)
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                OutlinedTextField(
                    value = minuteField,
                    onValueChange = { next ->
                        val digits = next.text.filter(Char::isDigit).take(2)
                        val v = digits.toIntOrNull()
                        if (digits.isEmpty() || (v != null && v <= 59)) {
                            minuteField = next.copy(text = digits, selection = TextRange(digits.length))
                            if (v != null) onTime(hour24, v)
                        }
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
                        onDone = { commitFields(); onDone() }
                    ),
                    modifier = Modifier
                        .width(86.dp)
                        .focusRequester(minuteFocus)
                        .onFocusChanged { state ->
                            minuteFocused = state.isFocused
                            if (state.isFocused) {
                                minuteField = minuteField.copy(selection = TextRange(0, minuteField.text.length))
                            } else {
                                commitFields()
                            }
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
                Spacer(Modifier.width(10.dp))
                val periodShape = RoundedCornerShape(10.dp)
                Column(
                    modifier = Modifier
                        .width(54.dp)
                        .height(72.dp)
                        .clip(periodShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, periodShape)
                ) {
                    PeriodButton(
                        label = stringResource(R.string.alarm_am),
                        selected = !isPm,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onClick = {
                            onDone()
                            isPm = false
                            onTime(to24(displayHour(hour24), isPm = false), minute)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    PeriodButton(
                        label = stringResource(R.string.alarm_pm),
                        selected = isPm,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onClick = {
                            onDone()
                            isPm = true
                            onTime(to24(displayHour(hour24), isPm = true), minute)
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
