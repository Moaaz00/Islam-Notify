package com.islamnotify.alarm.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.prayer_times.domain.model.PrayerTypes
import java.time.ZonedDateTime

/** One row of the "Prayers" group: the prayer and its iqama, side by side. */
private val PRAYER_ROWS = listOf(
    PrayerTypes.FAJR to PrayerTypes.IQAMA_FAJR,
    PrayerTypes.ZUHR to PrayerTypes.IQAMA_ZUHR,
    PrayerTypes.ASR to PrayerTypes.IQAMA_ASR,
    PrayerTypes.SUNSET to PrayerTypes.IQAMA_SUNSET,
    PrayerTypes.ISHA to PrayerTypes.IQAMA_ISHA
)

private val OTHER_TIMES = listOf(
    PrayerTypes.SUNRISE, PrayerTypes.DUHA, PrayerTypes.MIDNIGHT, PrayerTypes.LAST_THIRD
)

/**
 * "Choose a time": two groups instead of one long list. Prayers show adhan and iqama times side by
 * side under column labels; other times (sunrise, duha, midnight, last third) below. Tapping a
 * time picks it and closes the sheet. Times are today's (blank without a saved location).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrayerPickerSheet(
    selected: PrayerTypes,
    todayTimes: Map<PrayerTypes, ZonedDateTime>,
    onPick: (PrayerTypes) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
        ) {
            Text(stringResource(R.string.alarm_choose_time), fontFamily = MainFont, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(
                stringResource(R.string.alarm_todays_times),
                fontFamily = MainFont,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            GroupHeader(stringResource(R.string.alarm_group_prayers), columns = true)
            GroupCard {
                PRAYER_ROWS.forEachIndexed { index, (prayer, iqama) ->
                    if (index > 0) RowDivider()
                    PickerRow(prayer) {
                        TimeChip(prayer, todayTimes[prayer], prayer == selected, onPick)
                        TimeChip(iqama, todayTimes[iqama], iqama == selected, onPick)
                    }
                }
            }

            GroupHeader(stringResource(R.string.alarm_group_other), columns = false)
            GroupCard {
                OTHER_TIMES.forEachIndexed { index, type ->
                    if (index > 0) RowDivider()
                    PickerRow(type) {
                        TimeChip(type, todayTimes[type], type == selected, onPick)
                    }
                }
            }
        }
    }
}

private val CHIP_WIDTH = 64.dp

@Composable
private fun GroupHeader(title: String, columns: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 16.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            title.uppercase(),
            fontFamily = MainFont,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (columns) {
            ColumnLabel(stringResource(R.string.alarm_adhan))
            ColumnLabel(stringResource(R.string.alarm_iqama))
        }
    }
}

@Composable
private fun ColumnLabel(text: String) {
    Text(
        text,
        fontFamily = MainFont,
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.width(CHIP_WIDTH),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
}

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp)
    ) { content() }
}

@Composable
private fun RowDivider() = HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

@Composable
private fun PickerRow(type: PrayerTypes, chips: @Composable () -> Unit) {
    val context = LocalContext.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            painterResource(AlarmText.iconFor(type)),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            AlarmText.prayerName(context, type),
            fontFamily = MainFont,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        chips()
    }
}

@Composable
private fun TimeChip(type: PrayerTypes, time: ZonedDateTime?, isSelected: Boolean, onPick: (PrayerTypes) -> Unit) {
    val context = LocalContext.current
    val label = time?.let { AlarmText.time(context, it) } ?: "—"
    val name = AlarmText.prayerName(context, type)
    Box(
        modifier = Modifier
            .width(CHIP_WIDTH)
            .background(
                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                RoundedCornerShape(9.dp)
            )
            .border(
                1.dp,
                if (isSelected) Color.Transparent else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(9.dp)
            )
            .clickable(role = Role.RadioButton) { onPick(type) }
            .semantics {
                contentDescription = "$name $label"
                selected = isSelected
            }
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontFamily = MainFont,
            fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        )
    }
}
