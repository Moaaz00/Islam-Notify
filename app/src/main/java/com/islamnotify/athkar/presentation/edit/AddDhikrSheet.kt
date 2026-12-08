package com.islamnotify.athkar.presentation.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.islamnotify.R
import com.islamnotify.athkar.presentation.ContentText
import com.islamnotify.athkar.domain.CustomDhikrDraft
import com.islamnotify.athkar.domain.model.BuiltInSection
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.presentation.isArabicUi
import com.islamnotify.athkar.presentation.localized
import com.islamnotify.athkar.presentation.uiLocale
import com.islamnotify.main.presentation.MainFont

/**
 * Adds a dhikr to the list: an existing built-in one, or the user's own text. With [editing]
 * (one of the user's own athkar) only the form is shown, filled in, to change it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddDhikrSheet(
    sections: List<BuiltInSection>,
    catalog: List<CatalogEntry>,
    itemsInList: List<ListItem>,
    editing: ListItem?,
    onDismiss: () -> Unit,
    onAddExisting: (CatalogEntry, String?) -> Unit,
    onSaveCustom: (CustomDhikrDraft) -> Unit
) {
    var tab by rememberSaveable { mutableIntStateOf(if (editing != null) 1 else 0) }
    // Editing keeps the item where it is (even outside any section) unless a chip is picked.
    var section by rememberSaveable {
        mutableStateOf(if (editing != null) editing.sectionKey else sections.firstOrNull()?.key)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f).imePadding()) {
            if (editing == null) {
                PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.athkar_add_existing), fontFamily = MainFont) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.athkar_add_new), fontFamily = MainFont) })
                }
            }
            if (sections.isNotEmpty()) {
                SectionPicker(sections = sections, selected = section, onSelect = { section = it })
            }
            if (tab == 0) {
                ExistingTab(
                    catalog = catalog,
                    inList = itemsInList.mapNotNull { it.dhikrId }.toSet(),
                    onPick = { onAddExisting(it, section) }
                )
            } else {
                CustomForm(editing = editing, onSave = { onSaveCustom(it.copy(sectionKey = section)) })
            }
        }
    }
}

@Composable
private fun SectionPicker(sections: List<BuiltInSection>, selected: String?, onSelect: (String) -> Unit) {
    Column(modifier = Modifier.padding(top = 12.dp)) {
        Text(
            stringResource(R.string.athkar_field_section),
            fontFamily = MainFont,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(sections, key = { it.key }) { s ->
                FilterChip(
                    selected = s.key == selected,
                    onClick = { onSelect(s.key) },
                    label = { Text(localized(s.nameAr, s.nameEn).orEmpty(), fontFamily = MainFont, fontSize = 12.sp) }
                )
            }
        }
    }
}

@Composable
private fun ExistingTab(catalog: List<CatalogEntry>, inList: Set<String>, onPick: (CatalogEntry) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val arabic = isArabicUi()
    val normalized = remember(query) { AthkarEditViewModel.normalizeForSearch(query.trim()) }
    val shown = remember(catalog, normalized) {
        if (normalized.isEmpty()) catalog else catalog.filter { normalized in it.searchText }
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        placeholder = { Text(stringResource(R.string.athkar_search), fontFamily = MainFont) },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
    )
    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        var lastList: String? = null
        shown.forEachIndexed { index, entry ->
            if (entry.sourceListKey != lastList) {
                lastList = entry.sourceListKey
                item(key = "list:" + entry.sourceListKey) {
                    Text(
                        text = if (arabic) entry.listNameAr else entry.listNameEn,
                        fontFamily = MainFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp)
                    )
                }
            }
            // A list may hold the same dhikr twice, so the position is part of the key.
            item(key = "dhikr:$index:" + entry.sourceListKey + "/" + entry.dhikrId) {
                CatalogRow(entry = entry, added = entry.dhikrId in inList, onClick = { onPick(entry) })
            }
        }
        item { Spacer(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) }
    }
}

@Composable
private fun CatalogRow(entry: CatalogEntry, added: Boolean, onClick: () -> Unit) {
    val locale = uiLocale()
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (added) Modifier else Modifier.clickable(onClick = onClick))
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = entry.text,
                style = ContentText,
                fontFamily = MainFont,
                fontSize = 14.sp,
                color = if (added) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            if (added) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = stringResource(R.string.athkar_in_list),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Text(
                    text = "×" + String.format(locale, "%d", entry.count),
                    fontFamily = MainFont,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun CustomForm(editing: ListItem?, onSave: (CustomDhikrDraft) -> Unit) {
    var text by rememberSaveable { mutableStateOf(editing?.text.orEmpty()) }
    var count by rememberSaveable { mutableStateOf((editing?.target ?: 1).toString()) }
    var virtue by rememberSaveable { mutableStateOf(editing?.virtue.orEmpty()) }
    var reference by rememberSaveable { mutableStateOf(editing?.reference.orEmpty()) }
    var translation by rememberSaveable { mutableStateOf(editing?.translation.orEmpty()) }
    val target = count.toIntOrNull()?.takeIf { it in 1..9999 }
    val valid = text.isNotBlank() && target != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(2000) },
            label = { Text(stringResource(R.string.athkar_field_text), fontFamily = MainFont) },
            minLines = 3,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = translation,
            onValueChange = { translation = it.take(2000) },
            label = { Text(stringResource(R.string.athkar_field_translation), fontFamily = MainFont) },
            placeholder = { Text(stringResource(R.string.athkar_field_translation_hint), fontFamily = MainFont) },
            minLines = 2,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = count,
            onValueChange = { count = it.filter(Char::isDigit).take(4) },
            label = { Text(stringResource(R.string.athkar_field_count), fontFamily = MainFont) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.width(160.dp)
        )
        OutlinedTextField(
            value = virtue,
            onValueChange = { virtue = it.take(1000) },
            label = { Text(stringResource(R.string.athkar_field_virtue), fontFamily = MainFont) },
            placeholder = { Text(stringResource(R.string.athkar_field_virtue_hint), fontFamily = MainFont) },
            minLines = 2,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = reference,
            onValueChange = { reference = it.take(200) },
            label = { Text(stringResource(R.string.athkar_field_reference), fontFamily = MainFont) },
            placeholder = { Text(stringResource(R.string.athkar_field_reference_hint), fontFamily = MainFont) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = {
                if (target != null) {
                    onSave(CustomDhikrDraft(text = text, target = target, virtue = virtue, reference = reference, translation = translation, sectionKey = null))
                }
            },
            enabled = valid,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).navigationBarsPadding()
        ) {
            Text(stringResource(if (editing != null) R.string.athkar_save else R.string.athkar_add), fontFamily = MainFont)
        }
    }
}
