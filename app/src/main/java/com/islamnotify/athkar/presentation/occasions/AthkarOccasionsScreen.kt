package com.islamnotify.athkar.presentation.occasions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.athkar.presentation.isArabicUi
import com.islamnotify.athkar.presentation.mirrorInRtl
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.settings.presentation.SettingsNavigationItem
import com.islamnotify.settings.presentation.SettingsSection
import com.islamnotify.ui.theme.ExtendedTheme

/**
 * «أذكار أخرى»: the notes' chapters (أذكار الطعام, أذكار المسجد…) as sections and their occasions
 * (قبل الأكل, بعد الأكل…) as rows, built from the Settings screen's own section and row.
 */
@Composable
fun AthkarOccasionsScreen(
    onBack: () -> Unit,
    onOpenList: (Long) -> Unit,
    viewModel: AthkarOccasionsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val arabic = isArabicUi()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = ExtendedTheme.colors.backgroundGradient))
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Header(onBack = onBack)
            Box(modifier = Modifier.weight(1f)) {
                // Same layering as the athkar tab and the reader.
                Surface(
                    modifier = Modifier.fillMaxSize().offset(y = (-1).dp),
                    color = Color.White.copy(alpha = ExtendedTheme.colors.bg_alpha)
                ) { }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (state.loaded) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 24.dp, start = 24.dp, end = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            items(state.groups, key = { it.key }) { group ->
                                SettingsSection(title = if (arabic) group.nameAr else group.nameEn) {
                                    group.rows.forEachIndexed { index, row ->
                                        SettingsNavigationItem(
                                            title = if (arabic) row.nameAr else row.nameEn,
                                            // A count only when there is more than one, so a row
                                            // with one dhikr stays a plain title.
                                            subtitle = if (row.itemCount > 1) {
                                                pluralStringResource(R.plurals.athkar_items, row.itemCount, row.itemCount)
                                            } else null,
                                            showDivider = index < group.rows.lastIndex,
                                            onClick = { onOpenList(row.listId) }
                                        )
                                    }
                                }
                            }
                            item { Spacer(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(onBack: () -> Unit) {
    val onHeader = ExtendedTheme.colors.onHeader
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painter = painterResource(R.drawable.ic_back_arrow),
                contentDescription = stringResource(R.string.athkar_back),
                tint = onHeader,
                modifier = Modifier.size(24.dp).mirrorInRtl()
            )
        }
        Text(
            text = stringResource(R.string.athkar_other),
            color = onHeader,
            fontFamily = MainFont,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
