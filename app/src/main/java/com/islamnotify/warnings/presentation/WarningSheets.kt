package com.islamnotify.warnings.presentation

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.warnings.domain.PhoneFamily
import com.islamnotify.warnings.domain.PhoneMaker
import kotlinx.coroutines.launch
import java.text.NumberFormat

/**
 * Battery "Fix" (Plan 2 §9): what to change on this phone's maker, and one button to the app's
 * page in Android settings, where those battery options are.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatteryFixSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val maker = remember { PhoneMaker.of(Build.BRAND, Build.MANUFACTURER) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    WarningSheet(sheetState = sheetState, onDismiss = onDismiss) {
        SheetTitle(stringResource(R.string.warnings_battery_sheet_title))
        SheetText(
            if (maker.displayName != null) {
                stringResource(R.string.warnings_battery_sheet_text_maker, maker.displayName)
            } else {
                stringResource(R.string.warnings_battery_sheet_text_other)
            }
        )
        val numbers = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0])
        batterySteps(maker.family).forEachIndexed { index, step ->
            if (index > 0) Spacer(Modifier.height(12.dp))
            StepRow(number = numbers.format(index + 1), text = stringResource(step))
        }
        Spacer(Modifier.height(24.dp))
        SheetButton(stringResource(R.string.warnings_battery_sheet_open_settings)) {
            StatusFixes.openAppSettings(context)
            scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
        }
    }
}

/**
 * Asked when an alarm is saved on (Plan 2 §8), only while Android 14+ reports that full-screen
 * alarms are off. "Allow" opens Android's page for it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullScreenIntentSheet(onAllow: () -> Unit, onNotNow: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    WarningSheet(sheetState = sheetState, onDismiss = onNotNow) {
        SheetTitle(stringResource(R.string.warnings_full_screen_title))
        SheetText(stringResource(R.string.warnings_full_screen_sheet_text))
        Spacer(Modifier.height(12.dp))
        SheetButton(stringResource(R.string.warnings_action_allow)) {
            scope.launch { sheetState.hide() }.invokeOnCompletion { onAllow() }
        }
        TextButton(
            onClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { onNotNow() } },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp)
        ) {
            Text(
                text = stringResource(R.string.warnings_not_now),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** Families whose steps are known; the rest get the generic "Unrestricted" steps. */
private fun batterySteps(family: PhoneFamily): List<Int> = when (family) {
    PhoneFamily.SAMSUNG -> listOf(R.string.warnings_battery_samsung_step1, R.string.warnings_battery_samsung_step2)
    PhoneFamily.XIAOMI -> listOf(R.string.warnings_battery_xiaomi_step1, R.string.warnings_battery_xiaomi_step2)
    PhoneFamily.OPPO -> listOf(R.string.warnings_battery_oppo_step1, R.string.warnings_battery_oppo_step2)
    PhoneFamily.VIVO -> listOf(R.string.warnings_battery_vivo_step1)
    PhoneFamily.HUAWEI -> listOf(R.string.warnings_battery_huawei_step1, R.string.warnings_battery_huawei_step2)
    PhoneFamily.OTHER -> listOf(R.string.warnings_battery_other_step1, R.string.warnings_battery_other_step2)
}

// Styled like the app's other sheets: the alarm sheets' frame, title and description, and the old
// battery guide's numbered steps and button.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WarningSheet(sheetState: SheetState, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            content = content
        )
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(
        text = text,
        fontFamily = MainFont,
        fontSize = 18.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() }
    )
}

@Composable
private fun SheetText(text: String) {
    Text(
        text = text,
        fontFamily = MainFont,
        fontSize = 13.sp,
        // Without this the text takes bodyLarge's 24 sp line height, which spreads wrapped lines apart.
        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 12.dp)
    )
}

@Composable
private fun StepRow(number: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SheetButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ),
        contentPadding = PaddingValues(vertical = 14.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}
