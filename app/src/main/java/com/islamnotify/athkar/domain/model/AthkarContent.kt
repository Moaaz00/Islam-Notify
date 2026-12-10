package com.islamnotify.athkar.domain.model

/**
 * The built-in athkar shipped in `assets/athkar/athkar.json`, converted from the user's own notes.
 *
 * Only [Dhikr.text] is guaranteed; every other piece of information is optional and absent
 * (null / empty) when the source has no value for it. UI must not draw anything for an absent piece.
 */
data class AthkarContent(
    val athkar: Map<String, Dhikr>,
    val lists: List<BuiltInList>
) {
    fun list(key: String): BuiltInList? = lists.firstOrNull { it.key == key }

    /** The lists shown as cards on the athkar tab (morning, evening, …). */
    val dailyLists: List<BuiltInList> get() = lists.filter { it.kind == ListKind.DAILY }

    /** The «أذكار أخرى» screen: occasion lists grouped by chapter, in shipped order. */
    val occasionGroups: List<Pair<ListGroup, List<BuiltInList>>>
        get() = lists.filter { it.kind == ListKind.OCCASION && it.group != null }
            .groupBy { it.group!!.key }.values.map { it.first().group!! to it }

    /** The built-in item for [dhikrId] inside the list [listKey], or null if either is unknown. */
    fun item(listKey: String, dhikrId: String): BuiltInItem? =
        list(listKey)?.items?.firstOrNull { it.dhikrId == dhikrId }
}

data class Dhikr(
    val id: String,
    /** Short Arabic name (the note's name). Used in lists and the library, never on the reading page. */
    val title: String,
    val text: String,
    /** English meaning of [text]; shown under the Arabic in both UI languages. */
    val translation: String?,
    val hadiths: List<Hadith>,
    /** Where [translation] was copied from (e.g. "Sahih al-Bukhari 6306" and its link). */
    val translationFrom: List<TranslationSource> = emptyList()
)

data class TranslationSource(val name: String, val link: String?)

/** One narration. Every field is optional: notes differ in how much detail they record. */
data class Hadith(
    val text: String?,
    val narrator: String?,
    val source: String?,
    val grade: String?,
    /** The English collection and number (e.g. "Sahih Muslim 487a"), and its page. */
    val sourceEn: String? = null,
    val link: String? = null,
    /** The English hadith says the same in other words. */
    val similarWording: Boolean = false,
    /** The English hadith is another narration than the Arabic one above. */
    val otherSource: Boolean = false,
    /** The English page is a machine translation. */
    val machineTranslation: Boolean = false
) {
    val isEmpty: Boolean get() = text == null && narrator == null && source == null && grade == null && sourceEn == null
}

/** Daily lists are cards on the tab; occasion lists open from «أذكار أخرى». */
enum class ListKind { DAILY, OCCASION }

/** A chapter of the «أذكار أخرى» screen (e.g. «أذكار المسجد»). */
data class ListGroup(val key: String, val nameAr: String, val nameEn: String)

/** When to say a dhikr, shown above its text when the list's name doesn't already say it. */
data class Moment(val ar: String, val en: String?)

/** What the reader shows when a built-in dhikr has no virtue of its own. */
enum class VirtueDefault { DHIKR, DUA }

data class BuiltInList(
    val key: String,
    val nameAr: String,
    val nameEn: String,
    val sections: List<BuiltInSection>,
    val items: List<BuiltInItem>,
    val kind: ListKind = ListKind.DAILY,
    /** Set for occasion lists. */
    val group: ListGroup? = null
)

data class BuiltInSection(
    val key: String,
    val nameAr: String,
    val nameEn: String
)

data class BuiltInItem(
    val dhikrId: String,
    /** Per-list wording (e.g. أمسينا in the evening list); null = use [Dhikr.text]. */
    val text: String?,
    /**
     * Translation of the per-list wording. Only read when [text] is set: the dhikr's own
     * translation would describe the other wording (morning instead of evening).
     */
    val translation: String?,
    val count: Int,
    val sectionKey: String?,
    /** Prayers this item applies to (after-prayer list only); empty = every prayer. */
    val prayers: Set<AthkarPrayer>,
    val virtue: String?,
    val virtueEn: String?,
    val reference: String?,
    /** Reward levels in ascending count order; empty for an ordinary single-target dhikr. */
    val levels: List<RewardLevel>,
    /** [reference] as the English collection names it, for the English UI. */
    val referenceEn: String? = null,
    val virtueDefault: VirtueDefault = VirtueDefault.DHIKR,
    /** When to say it, if the note says so (e.g. «عند الرجوع من السفر»). */
    val occasion: Moment? = null
)

/**
 * The translation matching the wording on screen: a list with its own wording uses only its own
 * translation; otherwise the list's, then the dhikr's. [item] is null when the list dropped it.
 */
fun translationOf(item: BuiltInItem?, dhikr: Dhikr): String? =
    if (item?.text != null) item.translation else item?.translation ?: dhikr.translation

data class RewardLevel(
    val count: Int,
    val virtue: String?,
    val virtueEn: String?,
    val reference: String?
)

/** The five obligatory prayers, in daily order. */
enum class AthkarPrayer(val key: String) {
    FAJR("fajr"), ZUHR("zuhr"), ASR("asr"), MAGHRIB("maghrib"), ISHA("isha");

    companion object {
        fun fromKey(key: String): AthkarPrayer? = entries.firstOrNull { it.key == key }
    }
}

/** Keys of the daily built-in lists. The after-prayer list is the only one tracked per prayer. */
object BuiltInListKeys {
    const val MORNING = "morning"
    const val EVENING = "evening"
    const val AFTER_PRAYER = "after_prayer"
    const val SLEEP = "sleep"
    const val WAKING = "waking"
}
