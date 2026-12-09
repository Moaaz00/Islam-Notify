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
    val hadiths: List<Hadith>
)

/** One narration. Every field is optional: notes differ in how much detail they record. */
data class Hadith(
    val text: String?,
    val narrator: String?,
    val source: String?,
    val grade: String?
) {
    val isEmpty: Boolean get() = text == null && narrator == null && source == null && grade == null
}

data class BuiltInList(
    val key: String,
    val nameAr: String,
    val nameEn: String,
    val sections: List<BuiltInSection>,
    val items: List<BuiltInItem>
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
    val levels: List<RewardLevel>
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

/** Keys of the built-in lists. The after-prayer list is the only one tracked per prayer. */
object BuiltInListKeys {
    const val MORNING = "morning"
    const val EVENING = "evening"
    const val AFTER_PRAYER = "after_prayer"
    const val SLEEP = "sleep"
    const val WAKING = "waking"
}
