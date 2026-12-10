package com.islamnotify.athkar.data

import com.islamnotify.athkar.domain.model.AthkarContent
import com.islamnotify.athkar.domain.model.BuiltInItem
import com.islamnotify.athkar.domain.model.BuiltInList
import com.islamnotify.athkar.domain.model.ListItem
import com.islamnotify.athkar.domain.model.ListKind
import com.islamnotify.athkar.domain.model.Moment
import com.islamnotify.athkar.domain.model.VirtueDefault
import com.islamnotify.athkar.domain.model.translationOf

/** Turns stored items into [ListItem]s by merging in the shipped content. */
internal object ItemMerger {

    private const val TITLE_LENGTH = 40

    /**
     * @return null when the item points at a dhikr the content no longer has (the caller skips it
     *   and leaves a breadcrumb). The user's own athkar always resolve.
     */
    fun merge(entity: ItemEntity, content: AthkarContent): ListItem? {
        val target = entity.target.coerceAtLeast(1)
        val dhikrId = entity.dhikrId
        if (dhikrId == null) {
            val text = entity.customText?.trim().orEmpty()
            if (text.isEmpty()) return null
            return ListItem(
                id = entity.id,
                position = entity.position,
                sectionKey = entity.sectionKey,
                dhikrId = null,
                title = text.take(TITLE_LENGTH),
                text = text,
                translation = entity.customTranslation?.trim()?.takeIf { it.isNotEmpty() },
                target = target,
                virtue = entity.customVirtue?.trim()?.takeIf { it.isNotEmpty() },
                virtueEn = null,
                reference = entity.customReference?.trim()?.takeIf { it.isNotEmpty() },
                hadiths = emptyList(),
                levels = emptyList(),
                prayers = emptySet()
            )
        }

        val dhikr = content.athkar[dhikrId] ?: return null
        // The list's own version (wording, virtue, levels); if the content dropped it from that
        // list, fall back to the bare dhikr rather than losing the user's item.
        val source: BuiltInItem? = entity.sourceListKey?.let { content.item(it, dhikrId) }
        // Levels above the user's target are dropped. What remains is a real "smaller count
        // first" step only if some level is below the target.
        val fitting = source?.levels.orEmpty().filter { it.count <= target }
        val levels = if (fitting.any { it.count < target }) fitting else emptyList()
        // The plain virtue: none when levels carry the virtues; the matching level's when the
        // target equals exactly one level; none when the target is below every level (it earns
        // none of them); otherwise the item's own.
        val plain = when {
            levels.isNotEmpty() -> null
            fitting.size == 1 -> fitting[0].let { Triple(it.virtue, it.virtueEn, it.reference) }
            source?.levels.orEmpty().isNotEmpty() -> null
            else -> source?.let { Triple(it.virtue, it.virtueEn, it.reference) }
        }
        // The English reference names the same hadith as the Arabic one only when that is the item's own.
        val referenceEn = source?.referenceEn?.takeIf { plain?.third != null && plain.third == source.reference }
        return ListItem(
            id = entity.id,
            position = entity.position,
            sectionKey = entity.sectionKey,
            dhikrId = dhikrId,
            title = dhikr.title,
            text = source?.text ?: dhikr.text,
            translation = translationOf(source, dhikr),
            target = target,
            virtue = plain?.first,
            virtueEn = plain?.second,
            reference = plain?.third,
            hadiths = dhikr.hadiths,
            levels = levels,
            prayers = source?.prayers.orEmpty(),
            referenceEn = referenceEn,
            // Below every reward level the dhikr earns none of them: no default virtue either.
            virtueDefault = if (levels.isEmpty() && source?.levels.orEmpty().isNotEmpty() && fitting.isEmpty()) null
            else source?.virtueDefault ?: VirtueDefault.DHIKR,
            occasion = source?.occasion,
            sourceOccasion = entity.sourceListKey?.let(content::list)
                ?.takeIf { it.kind == ListKind.OCCASION }?.let { Moment(it.nameAr, it.nameEn) },
            sourceListKey = entity.sourceListKey,
            translationFrom = dhikr.translationFrom
        )
    }

    /** Fresh rows for a built-in list, in shipped order. */
    fun seedItems(listId: Long, list: BuiltInList): List<ItemEntity> =
        list.items.mapIndexed { index, item ->
            ItemEntity(
                listId = listId,
                position = index,
                sectionKey = item.sectionKey,
                sourceListKey = list.key,
                dhikrId = item.dhikrId,
                customText = null,
                customVirtue = null,
                customReference = null,
                customTranslation = null,
                target = item.count
            )
        }
}
