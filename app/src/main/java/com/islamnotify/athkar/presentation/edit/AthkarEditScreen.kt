package com.islamnotify.athkar.presentation.edit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.islamnotify.R
import com.islamnotify.athkar.presentation.ContentText
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.presentation.isArabicUi
import com.islamnotify.athkar.presentation.localized
import com.islamnotify.athkar.presentation.mirrorInRtl
import com.islamnotify.athkar.presentation.occasionLabel
import com.islamnotify.athkar.presentation.uiLocale
import com.islamnotify.main.presentation.MainFont
import com.islamnotify.ui.theme.ExtendedTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Highest count a dhikr can be set to (matches the repository's limit). */
private const val MAX_TARGET = 9999

private fun orderOf(items: List<ListItem>): List<Pair<Long, String?>> =
    items.map { it.id to it.sectionKey }

@Composable
fun AthkarEditScreen(
    onBack: () -> Unit,
    onListDeleted: () -> Unit,
    viewModel: AthkarEditViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val removedText = stringResource(R.string.athkar_removed)
    val undoText = stringResource(R.string.athkar_undo)

    var sheet by remember { mutableStateOf<SheetRequest?>(null) }
    var targetFor by remember { mutableStateOf<ListItem?>(null) }
    var confirm by remember { mutableStateOf<ConfirmAction?>(null) }
    var renaming by remember { mutableStateOf(false) }

    LaunchedEffect(state.deleted) { if (state.deleted) onListDeleted() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = ExtendedTheme.colors.backgroundGradient))
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            EditHeader(
                title = stringResource(R.string.athkar_edit_title, if (isArabicUi()) state.nameAr else state.nameEn),
                isBuiltIn = state.list?.isBuiltIn == true,
                enabled = state.loaded,
                onBack = onBack,
                onResetToday = { confirm = ConfirmAction.RESET_TODAY },
                onRestore = { confirm = ConfirmAction.RESTORE },
                onRename = { renaming = true },
                onDelete = { confirm = ConfirmAction.DELETE_LIST }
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
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (state.loaded) {
                            ReorderableItems(
                                items = state.items,
                                listKey = state.list?.builtInKey,
                                modifier = Modifier.weight(1f),
                                onOrderChanged = viewModel::saveOrder,
                                onStep = viewModel::stepTarget,
                                onReordered = { snackbar.currentSnackbarData?.dismiss() },
                                onTargetClick = { targetFor = it },
                                onItemClick = { if (it.isCustom) sheet = SheetRequest(editing = it) },
                                onDelete = { item ->
                                    viewModel.delete(item)
                                    scope.launch {
                                        snackbar.currentSnackbarData?.dismiss()
                                        val result = snackbar.showSnackbar(
                                            removedText, undoText, withDismissAction = false,
                                            duration = SnackbarDuration.Long
                                        )
                                        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(item)
                                    }
                                }
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        Button(
                            onClick = { sheet = SheetRequest(editing = null) },
                            enabled = state.loaded,
                            shape = RoundedCornerShape(24.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp)
                                .heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.athkar_add_dhikr), fontFamily = MainFont)
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp)
        ) { data ->
            // The light end of the app's green gradient reads well on the dark snackbar
            // (Material's default action colour is purple).
            Snackbar(data, actionColor = ExtendedTheme.colors.backgroundGradient.first())
        }
    }

    sheet?.let { request ->
        AddDhikrSheet(
            catalog = state.catalog,
            itemsInList = state.items,
            editing = request.editing,
            onDismiss = { sheet = null },
            onAddExisting = { entry, section -> viewModel.addExisting(entry, section); sheet = null },
            onSaveCustom = { draft ->
                val editing = request.editing
                if (editing != null) viewModel.updateCustom(editing, draft) else viewModel.addCustom(draft)
                sheet = null
            }
        )
    }

    targetFor?.let { item ->
        TargetDialog(
            initial = item.target,
            onDismiss = { targetFor = null },
            onConfirm = { viewModel.setTarget(item, it); targetFor = null }
        )
    }

    if (renaming) {
        RenameDialog(
            initial = state.list?.customName.orEmpty(),
            onDismiss = { renaming = false },
            onConfirm = { viewModel.rename(it); renaming = false }
        )
    }

    confirm?.let { action ->
        val (title, message, button) = when (action) {
            ConfirmAction.RESET_TODAY -> Triple(R.string.athkar_reset_today_title, R.string.athkar_reset_today_message, R.string.athkar_reset_confirm)
            ConfirmAction.RESTORE -> Triple(R.string.athkar_restore_title, R.string.athkar_restore_message, R.string.athkar_confirm)
            ConfirmAction.DELETE_LIST -> Triple(R.string.athkar_delete_list_title, R.string.athkar_delete_list_message, R.string.athkar_delete_item)
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(stringResource(title), fontFamily = MainFont, fontSize = 20.sp) },
            text = { Text(stringResource(message), fontFamily = MainFont) },
            confirmButton = {
                TextButton(onClick = {
                    // Undo of an earlier removal no longer applies after these.
                    snackbar.currentSnackbarData?.dismiss()
                    when (action) {
                        ConfirmAction.RESET_TODAY -> viewModel.resetToday()
                        ConfirmAction.RESTORE -> viewModel.restoreDefault()
                        ConfirmAction.DELETE_LIST -> viewModel.deleteList()
                    }
                    confirm = null
                }) { Text(stringResource(button), fontFamily = MainFont) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.athkar_cancel), fontFamily = MainFont) }
            }
        )
    }
}

private data class SheetRequest(val editing: ListItem?)

private enum class ConfirmAction { RESET_TODAY, RESTORE, DELETE_LIST }

@Composable
private fun EditHeader(
    title: String,
    isBuiltIn: Boolean,
    enabled: Boolean,
    onBack: () -> Unit,
    onResetToday: () -> Unit,
    onRestore: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val onHeader = ExtendedTheme.colors.onHeader
    var menu by remember { mutableStateOf(false) }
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
            text = title,
            color = onHeader,
            fontFamily = MainFont,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Box {
            IconButton(onClick = { menu = true }, enabled = enabled) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.athkar_more), tint = onHeader)
            }
            DropdownMenu(
                expanded = menu,
                onDismissRequest = { menu = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                MenuItem(R.string.athkar_menu_reset_today) { menu = false; onResetToday() }
                if (isBuiltIn) {
                    MenuItem(R.string.athkar_menu_restore) { menu = false; onRestore() }
                } else {
                    MenuItem(R.string.athkar_menu_rename) { menu = false; onRename() }
                    MenuItem(R.string.athkar_menu_delete_list) { menu = false; onDelete() }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(label: Int, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label), fontFamily = MainFont) }, onClick = onClick)
}

/**
 * The list with drag handles. Order changes are kept locally while dragging and saved on drop;
 * the database's order replaces them again once nothing is being dragged.
 */
@Composable
private fun ReorderableItems(
    items: List<ListItem>,
    listKey: String?,
    modifier: Modifier,
    onOrderChanged: (List<Pair<Long, String?>>) -> Unit,
    onReordered: () -> Unit,
    onStep: (ListItem, Int) -> Unit,
    onTargetClick: (ListItem) -> Unit,
    onItemClick: (ListItem) -> Unit,
    onDelete: (ListItem) -> Unit
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var entries by remember { mutableStateOf(items) }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    // The order when the drag began. (The drag callbacks outlive recompositions, so they must not
    // compare against `items`, which may be an older list by then.)
    var orderAtDragStart by remember { mutableStateOf<List<Pair<Long, String?>>>(emptyList()) }

    LaunchedEffect(items) {
        if (draggingId == null) entries = items
    }

    fun moveIfNeeded() {
        val id = draggingId ?: return
        val visible = listState.layoutInfo.visibleItemsInfo
        val current = visible.firstOrNull { it.key == id } ?: return
        val center = current.offset + dragOffset + current.size / 2f
        val target = visible.firstOrNull {
            it.key != id && it.index < entries.size && center > it.offset && center < it.offset + it.size
        } ?: return
        val from = current.index
        val to = target.index
        entries = entries.toMutableList().apply { add(to, removeAt(from)) }
        val newOffset = if (to > from) target.offset + target.size - current.size else target.offset
        dragOffset -= newOffset - current.offset
    }

    fun endDrag() {
        if (draggingId == null) return
        draggingId = null
        dragOffset = 0f
        val newOrder = orderOf(entries)
        if (newOrder != orderAtDragStart) {
            onOrderChanged(newOrder)
            onReordered()
        }
    }

    // Scroll while an item is held near the top or bottom edge.
    LaunchedEffect(draggingId) {
        if (draggingId == null) return@LaunchedEffect
        val edge = with(density) { 56.dp.toPx() }
        val step = with(density) { 6.dp.toPx() }
        while (true) {
            val info = listState.layoutInfo
            val current = info.visibleItemsInfo.firstOrNull { it.key == draggingId }
            if (current != null) {
                val top = current.offset + dragOffset
                val bottom = top + current.size
                val delta = when {
                    dragOffset < 0 && top < info.viewportStartOffset + edge -> -step
                    dragOffset > 0 && bottom > info.viewportEndOffset - edge -> step
                    else -> 0f
                }
                if (delta != 0f) {
                    val consumed = listState.scrollBy(delta)
                    dragOffset += consumed
                    moveIfNeeded()
                }
            }
            delay(16)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(entries, key = { it.id }) { item ->
            val dragging = item.id == draggingId
            val rowModifier = if (dragging) {
                Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset }
            } else {
                Modifier.animateItem()
            }
            EditRow(
                item = item,
                occasion = occasionLabel(item, listKey),
                dragging = dragging,
                modifier = rowModifier,
                handle = Modifier.pointerInput(item.id) {
                    detectDragGestures(
                        onDragStart = {
                            draggingId = item.id
                            dragOffset = 0f
                            orderAtDragStart = orderOf(entries)
                        },
                        onDragEnd = { endDrag() },
                        onDragCancel = { endDrag() },
                        onDrag = { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            moveIfNeeded()
                        }
                    )
                },
                onStep = { onStep(item, it) },
                onTargetClick = { onTargetClick(item) },
                onClick = { onItemClick(item) },
                onDelete = { onDelete(item) }
            )
        }
    }
}

@Composable
private fun EditRow(
    item: ListItem,
    occasion: String?,
    dragging: Boolean,
    modifier: Modifier,
    handle: Modifier,
    onStep: (Int) -> Unit,
    onTargetClick: () -> Unit,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (dragging) Modifier.shadow(8.dp, RoundedCornerShape(16.dp)) else Modifier),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = handle.size(width = 44.dp, height = 60.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_athkar_drag),
                    contentDescription = stringResource(R.string.athkar_drag),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .then(if (item.isCustom) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(vertical = 8.dp)
            ) {
                // An occasion dhikr is known by its occasion («بعد الأكل»), with its start under it.
                occasion?.let {
                    Text(
                        text = it,
                        fontFamily = MainFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = item.title,
                    style = ContentText,
                    fontFamily = MainFont,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Stepper(value = item.target, onStep = onStep, onValueClick = onTargetClick)
            IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.athkar_delete_item),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun Stepper(value: Int, onStep: (Int) -> Unit, onValueClick: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(start = 4.dp)
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StepButton(R.drawable.ic_remove, stringResource(R.string.athkar_decrease), enabled = value > 1) { onStep(-1) }
        Text(
            text = value.localized(uiLocale()),
            fontFamily = MainFont,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .widthIn(min = 28.dp)
                .clickable(onClick = onValueClick)
                .padding(vertical = 6.dp)
        )
        StepButton(R.drawable.ic_add, stringResource(R.string.athkar_increase), enabled = value < MAX_TARGET) { onStep(1) }
    }
}

/** The app's own ic_add / ic_remove, as in its other steppers. */
@Composable
internal fun StepButton(icon: Int, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(32.dp)) {
        Icon(
            painter = painterResource(icon),
            contentDescription = description,
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun TargetDialog(initial: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var text by remember { mutableStateOf(initial.toString()) }
    val value = text.toIntOrNull()?.takeIf { it in 1..MAX_TARGET }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.athkar_field_count), fontFamily = MainFont, fontSize = 20.sp) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { new -> text = new.filter(Char::isDigit).take(4) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.width(140.dp)
            )
        },
        confirmButton = {
            TextButton(onClick = { value?.let(onConfirm) }, enabled = value != null) {
                Text(stringResource(R.string.athkar_save), fontFamily = MainFont)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.athkar_cancel), fontFamily = MainFont) }
        }
    )
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.athkar_menu_rename), fontFamily = MainFont, fontSize = 20.sp) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                singleLine = true,
                label = { Text(stringResource(R.string.athkar_list_name), fontFamily = MainFont) },
                shape = RoundedCornerShape(12.dp)
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.athkar_save), fontFamily = MainFont)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.athkar_cancel), fontFamily = MainFont) }
        }
    )
}
