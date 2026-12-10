package com.islamnotify.athkar.presentation.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.athkar.presentation.ContentText
import com.islamnotify.athkar.domain.CountState
import com.islamnotify.athkar.domain.Counting
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.AthkarSettings
import com.islamnotify.athkar.domain.model.Hadith
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.TranslationSource
import com.islamnotify.athkar.domain.model.VirtueDefault
import com.islamnotify.athkar.presentation.AthkarHaptics
import com.islamnotify.athkar.presentation.isArabicUi
import com.islamnotify.athkar.presentation.localized
import com.islamnotify.athkar.presentation.occasionLabel
import com.islamnotify.athkar.presentation.mirrorInRtl
import com.islamnotify.athkar.presentation.prayerIcon
import com.islamnotify.athkar.presentation.prayerName
import com.islamnotify.athkar.presentation.uiLocale
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.ui.theme.ExtendedTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Pause after the last count before moving to the next dhikr, so the full ring is seen. */
private const val ADVANCE_DELAY_MS = 450L

@Composable
fun AthkarReaderScreen(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    viewModel: AthkarReaderViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Reading a list with the phone on the desk must not dim the screen. Set on resume and
    // cleared on pause (not on dispose): when a second reader opens on top, the old one pauses
    // before the new one resumes, so the old one can't switch it off under the new one.
    val view = LocalView.current
    LifecycleResumeEffect(view) {
        view.keepScreenOn = true
        // Back from the background after Fajr (or a new prayer) → move to the new session.
        viewModel.refreshSession()
        onPauseOrDispose { view.keepScreenOn = false }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = ExtendedTheme.colors.backgroundGradient))
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ReaderHeader(
                state = state,
                onBack = onBack,
                onEdit = { state.list?.let { onEdit(it.id) } },
                onSelectPrayer = viewModel::selectPrayer
            )
            Box(modifier = Modifier.weight(1f)) {
                Surface(
                    modifier = Modifier.fillMaxSize().offset(y = (-1).dp),
                    color = Color.White.copy(alpha = ExtendedTheme.colors.bg_alpha)
                ) { }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when {
                        !state.loaded -> Unit
                        state.items.isEmpty() -> EmptyList()
                        // A new pager per session, opened on its first unfinished dhikr.
                        else -> key(state.list?.id, state.prayer) {
                            ReaderPager(state = state, viewModel = viewModel, onBack = onBack)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderHeader(
    state: ReaderUiState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onSelectPrayer: (AthkarPrayer) -> Unit
) {
    val onHeader = ExtendedTheme.colors.onHeader
    Column(modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_back_arrow),
                    contentDescription = stringResource(R.string.athkar_back),
                    tint = onHeader,
                    modifier = Modifier.size(24.dp).mirrorInRtl()
                )
            }
            Text(
                text = if (isArabicUi()) state.nameAr else state.nameEn,
                color = onHeader,
                fontFamily = MainFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onEdit, enabled = state.list != null) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = stringResource(R.string.athkar_edit),
                    tint = onHeader,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (state.prayer != null) {
            PrayerChips(selected = state.prayer, done = state.prayersDone, onSelect = onSelectPrayer)
        }
        // One dhikr needs no progress bar: its counter already says it.
        if (state.items.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val progress by animateFloatAsState(state.doneCount.toFloat() / state.items.size, label = "progress")
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.weight(1f).height(4.dp).clip(CircleShape),
                    color = onHeader,
                    trackColor = onHeader.copy(alpha = 0.25f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {}
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.athkar_progress_short, state.doneCount, state.items.size),
                    color = onHeader,
                    fontFamily = MainFont,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun PrayerChips(selected: AthkarPrayer, done: Set<AthkarPrayer>, onSelect: (AthkarPrayer) -> Unit) {
    val onHeader = ExtendedTheme.colors.onHeader
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AthkarPrayer.entries.forEach { prayer ->
            val isSelected = prayer == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) onHeader.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(prayer) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box {
                    Icon(
                        painter = painterResource(prayerIcon(prayer)),
                        contentDescription = null,
                        tint = onHeader,
                        modifier = Modifier.size(22.dp)
                    )
                    if (prayer in done) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = stringResource(R.string.athkar_done),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = 4.dp, y = 4.dp)
                                .size(12.dp)
                                .background(onHeader, CircleShape)
                        )
                    }
                }
                Text(
                    text = stringResource(prayerName(prayer)),
                    color = onHeader,
                    fontFamily = MainFont,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ReaderPager(state: ReaderUiState, viewModel: AthkarReaderViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = remember(context) { AthkarHaptics(context) }
    val scope = rememberCoroutineScope()
    val pageCount = state.items.size + 1 // + the finish page
    val pager = rememberPagerState(initialPage = state.initialPage) { pageCount }
    var resetTarget by remember { mutableStateOf<ListItem?>(null) }
    var hadithFor by remember { mutableStateOf<ListItem?>(null) }

    HorizontalPager(
        state = pager,
        modifier = Modifier.fillMaxSize(),
        beyondViewportPageCount = 1,
        key = { page -> state.items.getOrNull(page)?.id ?: Long.MIN_VALUE }
    ) { page ->
        val item = state.items.getOrNull(page)
        if (item == null) {
            FinishPage(
                name = if (isArabicUi()) state.nameAr else state.nameEn,
                isOccasion = state.list?.isOccasion == true,
                onBack = onBack,
                onReadAgain = { scope.launch { pager.animateScrollToPage(0) } }
            )
        } else {
            DhikrPage(
                item = item,
                moment = momentLine(item, state),
                countState = Counting.state(item, state.count(item)),
                settings = state.settings,
                pager = pager,
                page = page,
                onTap = {
                    when (viewModel.tap(item)) {
                        null -> Unit
                        Counting.TapResult.COUNTED -> if (state.settings.vibrate) haptics.tick()
                        Counting.TapResult.LEVEL -> if (state.settings.vibrate) haptics.strong()
                        Counting.TapResult.COMPLETE -> {
                            if (state.settings.vibrate) haptics.strong()
                            scope.launch {
                                delay(ADVANCE_DELAY_MS)
                                // Only if the reader is still on this dhikr.
                                if (pager.currentPage == page) pager.animateScrollToPage(page + 1)
                            }
                        }
                    }
                },
                onLongPressCounter = { if (state.count(item) > 0) resetTarget = item },
                onOpenHadith = { hadithFor = item },
                onTextScale = viewModel::setTextScale,
                onMove = { target -> scope.launch { pager.animateScrollToPage(target) } }
            )
        }
    }

    resetTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { resetTarget = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(R.string.athkar_reset_title), fontFamily = MainFont, fontSize = 20.sp) },
            text = {
                Text(
                    stringResource(R.string.athkar_reset_message, item.title, state.count(item)),
                    fontFamily = MainFont
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.reset(item); resetTarget = null }) {
                    Text(stringResource(R.string.athkar_reset_confirm), fontFamily = MainFont)
                }
            },
            dismissButton = {
                TextButton(onClick = { resetTarget = null }) {
                    Text(stringResource(R.string.athkar_cancel), fontFamily = MainFont)
                }
            }
        )
    }

    hadithFor?.let { item ->
        HadithSheet(
            hadiths = item.hadiths,
            translationFrom = if (state.settings.showTranslation && item.translation != null) item.translationFrom else emptyList(),
            onDismiss = { hadithFor = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DhikrPage(
    item: ListItem,
    moment: String?,
    countState: CountState,
    settings: AthkarSettings,
    pager: PagerState,
    page: Int,
    onTap: () -> Unit,
    onLongPressCounter: () -> Unit,
    onOpenHadith: () -> Unit,
    onTextScale: (Float) -> Unit,
    onMove: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp)
            .navigationBarsPadding()
            .padding(bottom = 12.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                PageCorners(
                    item = item,
                    countState = countState,
                    textScale = settings.textScale,
                    onOpenHadith = onOpenHadith,
                    onTextScale = onTextScale
                )
                // One scroll for the dhikr, its translation and the virtue, in that order of weight:
                // the Arabic largest and darkest, the translation right under it as its gloss, the
                // virtue after a line under its own label. The counter below never scrolls away.
                val scroll = rememberScrollState()
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        moment?.let {
                            Text(
                                text = it,
                                style = ContentText,
                                fontFamily = MainFont,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 10.dp)
                            )
                        }
                        Text(
                            text = item.text,
                            style = ContentText,
                            fontFamily = MainFont,
                            fontSize = (21 * settings.textScale).sp,
                            lineHeight = (21 * settings.textScale * 1.9f).sp,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (settings.showTranslation) {
                            item.translation?.let { Translation(text = it, textScale = settings.textScale) }
                        }
                        Virtue(item = item, countState = countState)
                    }
                    // A soft edge while there is more below, so a long page doesn't look finished.
                    if (scroll.canScrollForward) {
                        val surface = MaterialTheme.colorScheme.surface
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(40.dp)
                                .background(Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface)))
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            PageArrow(
                next = false,
                enabled = page > 0,
                onClick = { onMove(page - 1) }
            )
            CounterRing(countState = countState, onTap = onTap, onLongPress = onLongPressCounter)
            PageArrow(
                next = true,
                enabled = page < pager.pageCount - 1,
                onClick = { onMove(page + 1) }
            )
        }
        Text(
            text = when {
                !settings.hintSeen -> stringResource(R.string.athkar_hint_tap)
                // Only right at the level; after the next tap it's the reset hint again.
                countState.reachedLevel?.count == countState.count && !countState.isComplete ->
                    stringResource(R.string.athkar_hint_continue, countState.ringTarget)
                else -> stringResource(R.string.athkar_hint_reset)
            },
            fontFamily = MainFont,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        )
    }
}

/**
 * When to say the dhikr, if the header doesn't already say it: the moment its note names
 * («عند الرجوع من السفر»), or the occasion it came from when read in another list.
 */
@Composable
private fun momentLine(item: ListItem, state: ReaderUiState): String? {
    val header = if (isArabicUi()) state.nameAr else state.nameEn
    return occasionLabel(item, state.list?.builtInKey)?.takeIf { it != header && it != state.nameAr }
}

/**
 * Top corners of the card: the source chip (opens the full hadith) and the text-size control.
 * The chip follows the reward on screen for dhikr with levels; with a hadith but no source it
 * reads "Hadith". Taps here never count.
 */
@Composable
private fun PageCorners(
    item: ListItem,
    countState: CountState,
    textScale: Float,
    onOpenHadith: () -> Unit,
    onTextScale: (Float) -> Unit
) {
    val hasHadith = item.hadiths.any { !it.isEmpty }
    // The English UI names the English collection when the research found one for the same
    // hadith; another narration's English source only stands in when there is no reference.
    val english = when {
        isArabicUi() -> null
        item.referenceEn != null -> item.referenceEn
        item.reference == null -> item.hadiths.firstNotNullOfOrNull { it.sourceEn }
        else -> null
    }
    val reference = countState.nextLevel?.reference
        ?: countState.reachedLevel?.reference
        ?: english
        ?: item.reference
        ?: item.hadiths.firstNotNullOfOrNull { it.source }
        ?: if (hasHadith) stringResource(R.string.athkar_hadith) else null
    var showSize by remember { mutableStateOf(false) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (reference != null) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier
                    .widthIn(max = 220.dp)
                    .clip(RoundedCornerShape(50))
                    .then(if (hasHadith) Modifier.clickable(onClick = onOpenHadith) else Modifier)
            ) {
                Text(
                    text = reference,
                    fontFamily = MainFont,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Box {
            IconButton(onClick = { showSize = true }, modifier = Modifier.size(36.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_athkar_text_size),
                    contentDescription = stringResource(R.string.athkar_text_size),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = showSize,
                onDismissRequest = { showSize = false },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.width(240.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(
                        stringResource(R.string.athkar_text_size),
                        fontFamily = MainFont,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Slider(
                        value = textScale,
                        onValueChange = onTextScale,
                        valueRange = AthkarSettings.MIN_TEXT_SCALE..AthkarSettings.MAX_TEXT_SCALE,
                        steps = 7,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.65f),
                            inactiveTrackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                            inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    )
                }
            }
        }
    }
}

/**
 * The English meaning, right under the Arabic with no line between so it reads as part of it.
 * Smaller and softer than the dhikr but darker than the virtue; scales with the text size.
 */
@Composable
private fun Translation(text: String, textScale: Float) {
    Text(
        text = text,
        style = ContentText,
        fontFamily = MainFont,
        fontSize = (14 * textScale).sp,
        lineHeight = (14 * textScale * 1.6f).sp,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
        modifier = Modifier.padding(top = 10.dp).widthIn(max = 300.dp)
    )
}

/**
 * The virtue (fadl), after a line and under its own label so it never reads as the translation.
 * With reward levels: the next level's reward first; once a level is reached, a check with that
 * reward and the next level's reward. Nothing at all (no line, no label) when there is none.
 */
@Composable
private fun Virtue(item: ListItem, countState: CountState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // A built-in dhikr whose note gives no virtue gets the app's own «ذكر طيب» / «دعاء طيب»;
    // the user's own athkar (virtueDefault null) get nothing.
    val default = when (item.virtueDefault) {
        VirtueDefault.DHIKR -> stringResource(R.string.athkar_virtue_default_dhikr)
        VirtueDefault.DUA -> stringResource(R.string.athkar_virtue_default_dua)
        null -> null
    }
    val plain = if (item.levels.isEmpty()) localized(item.virtue, item.virtueEn) ?: default else null
    val reached = if (item.levels.isEmpty()) null else countState.reachedLevel
    val next = if (item.levels.isEmpty()) null else countState.nextLevel
    val nextReward = next?.let { localized(it.virtue, it.virtueEn) }
    if (plain == null && reached == null && nextReward == null) return

    HorizontalDivider(
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
    Text(
        text = stringResource(R.string.athkar_virtue_label),
        fontFamily = MainFont,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp)
    )
    plain?.let { VirtueText(it, muted, top = 4.dp) }
    if (reached != null) {
        val reward = localized(reached.virtue, reached.virtueEn)
        Row(
            modifier = Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 2.dp).size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (reward != null) stringResource(R.string.athkar_level_reached, reached.count, reward)
                else stringResource(R.string.athkar_level_reached_plain, reached.count),
                fontFamily = MainFont,
                fontSize = 13.sp,
                lineHeight = 21.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (next != null && nextReward != null) {
            VirtueText(stringResource(R.string.athkar_level_next, next.count) + " " + nextReward, muted, top = 8.dp)
        }
    } else if (nextReward != null) {
        VirtueText(nextReward, muted, top = 4.dp)
    }
}

@Composable
private fun VirtueText(text: String, color: Color, top: Dp) {
    Text(
        text = text,
        style = ContentText,
        fontFamily = MainFont,
        fontSize = 13.sp,
        lineHeight = 21.sp,
        textAlign = TextAlign.Center,
        color = color,
        modifier = Modifier.padding(top = top)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CounterRing(countState: CountState, onTap: () -> Unit, onLongPress: () -> Unit) {
    val locale = uiLocale()
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "counterScale"
    )
    val fraction by animateFloatAsState(
        targetValue = countState.count.toFloat() / countState.ringTarget.coerceAtLeast(1),
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "ring"
    )
    // Expanding concentric wave on each count increment (skipped on initial composition).
    val pulse = remember { Animatable(1f) }
    var lastCount by remember { mutableIntStateOf(countState.count) }
    LaunchedEffect(countState.count) {
        val grew = countState.count > lastCount
        lastCount = countState.count
        if (grew) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing))
        } else if (pulse.value < 1f) {
            pulse.snapTo(1f)
        }
    }

    Surface(
        modifier = Modifier
            .size(132.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = CircleShape,
        color = surfaceColor,
        shadowElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = primary),
                    onClick = onTap,
                    onLongClick = onLongPress
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                val stroke = 8.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                val maxInnerRadius = (size.minDimension / 2f) - stroke

                if (countState.isComplete) {
                    drawCircle(color = primary.copy(alpha = 0.08f), radius = maxInnerRadius)
                }

                // Concentric tap wave expanding smoothly to the ring edge and fading out.
                val p = pulse.value
                if (p < 1f) {
                    val alpha = (1f - p) * 0.24f
                    drawCircle(
                        color = primary.copy(alpha = alpha),
                        radius = maxInnerRadius * (0.28f + 0.72f * p)
                    )
                    drawCircle(
                        color = primary.copy(alpha = (1f - p) * 0.40f),
                        radius = maxInnerRadius * (0.35f + 0.65f * p),
                        style = Stroke(width = (2.dp.toPx() * (1f - p)).coerceAtLeast(0.5f))
                    )
                }

                drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                drawArc(
                    primary, -90f, 360f * fraction.coerceIn(0f, 1f), false,
                    Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (countState.isComplete) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = primary, modifier = Modifier.size(34.dp))
                } else {
                    Text(
                        text = String.format(locale, "%d", countState.count),
                        fontFamily = MainFont,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.athkar_count_of, countState.ringTarget),
                        fontFamily = MainFont,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** The app's chevron (it points right); flipped for "previous" and again in right-to-left. */
@Composable
private fun PageArrow(next: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = { if (enabled) onClick() },
        modifier = Modifier
            .size(48.dp)
            .background(MaterialTheme.colorScheme.surface, CircleShape)
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_settings_navigation_arrow),
            contentDescription = stringResource(if (next) R.string.athkar_next else R.string.athkar_previous),
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .size(24.dp)
                .mirrorInRtl()
                .rotate(if (next) 0f else 180f)
        )
    }
}

@Composable
private fun FinishPage(name: String, isOccasion: Boolean, onBack: () -> Unit, onReadAgain: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(72.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(40.dp))
        }
        Text(
            // An occasion is said again next time, so it is simply "done", not a completed list.
            text = if (isOccasion) stringResource(R.string.athkar_finished_occasion)
            else stringResource(R.string.athkar_finished_title, name),
            fontFamily = MainFont,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 20.dp, bottom = 24.dp)
        )
        Button(
            onClick = onBack,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                stringResource(if (isOccasion) R.string.athkar_finished_occasion_back else R.string.athkar_finished_back),
                fontFamily = MainFont
            )
        }
        TextButton(onClick = onReadAgain, modifier = Modifier.padding(top = 4.dp)) {
            Text(stringResource(R.string.athkar_review), fontFamily = MainFont)
        }
    }
}

@Composable
private fun EmptyList() {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            stringResource(R.string.athkar_empty_list),
            fontFamily = MainFont,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HadithSheet(hadiths: List<Hadith>, translationFrom: List<TranslationSource>, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            Text(
                stringResource(R.string.athkar_hadith),
                fontFamily = MainFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            hadiths.filterNot { it.isEmpty }.forEachIndexed { index, hadith ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 18.dp), color = MaterialTheme.colorScheme.outline)
                hadith.text?.let {
                    Text(
                        it,
                        style = ContentText,
                        fontFamily = MainFont,
                        fontSize = 15.sp,
                        lineHeight = 26.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                val hasText = !hadith.text.isNullOrBlank()
                val hasDetails = !hadith.narrator.isNullOrBlank() ||
                    !hadith.source.isNullOrBlank() ||
                    !hadith.grade.isNullOrBlank()
                if (hasText && hasDetails) {
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                HadithField(R.string.athkar_hadith_narrator, hadith.narrator)
                HadithField(R.string.athkar_hadith_source, hadith.source)
                HadithField(R.string.athkar_hadith_grade, hadith.grade)
                hadith.sourceEn?.let { name ->
                    val tags = listOfNotNull(
                        stringResource(R.string.athkar_hadith_english),
                        if (hadith.similarWording) stringResource(R.string.athkar_hadith_similar) else null,
                        if (hadith.otherSource) stringResource(R.string.athkar_hadith_other_source) else null,
                        if (hadith.machineTranslation) stringResource(R.string.athkar_hadith_machine) else null
                    )
                    LinkRow(name = name, tag = tags.joinToString(" · "), link = hadith.link)
                }
            }
            if (translationFrom.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 18.dp), color = MaterialTheme.colorScheme.outline)
                translationFrom.forEach { source ->
                    LinkRow(name = source.name, tag = stringResource(R.string.athkar_translation_from), link = source.link)
                }
            }
        }
    }
}

/** An English source: its name, a muted tag, and a chevron opening its page in the browser. */
@Composable
private fun LinkRow(name: String, tag: String, link: String?) {
    val uriHandler = LocalUriHandler.current
    val open = link?.takeIf { it.startsWith("https://") }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (open == null) Modifier
                else Modifier.clickable(onClickLabel = stringResource(R.string.athkar_open_link, name)) {
                    // No browser (or a blocked one) must not crash the reader.
                    runCatching { uriHandler.openUri(open) }
                }
            )
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                name,
                style = ContentText,
                fontFamily = MainFont,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                tag,
                fontFamily = MainFont,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (open != null) {
            Icon(
                painter = painterResource(R.drawable.ic_settings_navigation_arrow),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp).mirrorInRtl()
            )
        }
    }
}

@Composable
private fun HadithField(label: Int, value: String?) {
    if (value.isNullOrBlank()) return
    Row(modifier = Modifier.padding(top = 8.dp)) {
        Text(
            stringResource(label),
            fontFamily = MainFont,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp)
        )
        Text(value, style = ContentText, fontFamily = MainFont, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
