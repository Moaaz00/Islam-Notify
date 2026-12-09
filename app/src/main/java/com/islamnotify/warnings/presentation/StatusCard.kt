package com.islamnotify.warnings.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.main.presentation.MainFont

/**
 * The warning card (Plan 1 §2, Plan 2 §6–§9): warm amber, a bold first line, one action, and "×"
 * only where the card may be hidden ([onClose] non-null; the home screen).
 * Sizes are the home card's (12 dp corners, 13/18 sp text, 14 sp action, 40 dp close area).
 */
@Composable
fun StatusCard(
    title: String,
    text: String,
    action: String,
    onAction: () -> Unit,
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val background = if (dark) StatusCardColors.darkBackground else StatusCardColors.background
    val content = if (dark) StatusCardColors.darkText else StatusCardColors.text
    Surface(shape = RoundedCornerShape(12.dp), color = background, contentColor = content, modifier = modifier) {
        // Intrinsic height: the action and "×" fill the card's height, so their touch areas do too.
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp, top = 8.dp, bottom = 8.dp)
                    // Read as one sentence by TalkBack.
                    .semantics(mergeDescendants = true) {}
            ) {
                Text(
                    text = title,
                    color = content,
                    fontFamily = MainFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
                Text(
                    text = text,
                    color = content,
                    fontFamily = MainFont,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = action,
                    color = content,
                    fontFamily = MainFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            if (onClose != null) {
                val closeLabel = stringResource(R.string.warnings_close)
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .fillMaxHeight()
                        .clickable(role = Role.Button, onClickLabel = closeLabel, onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = closeLabel,
                        tint = content.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

/** The plan's card colours, in light and in the app's dark themes. */
private object StatusCardColors {
    val background = Color(0xFFF7E9DC)
    val text = Color(0xFF6B3A10)
    val darkBackground = Color(0xFF3A2A1C)
    val darkText = Color(0xFFE7A063)
}
