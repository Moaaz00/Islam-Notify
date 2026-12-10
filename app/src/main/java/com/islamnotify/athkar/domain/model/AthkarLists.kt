package com.islamnotify.athkar.domain.model

/**
 * A list as the user has it: a built-in list (possibly edited) or one they created.
 *
 * @param builtInKey one of [BuiltInListKeys] for built-in lists, null for the user's own lists.
 * @param customName the user's name for their own list; null for built-in lists, whose name is
 *   localised from the content.
 */
data class AthkarList(
    val id: Long,
    val builtInKey: String?,
    val customName: String?,
    val position: Int,
    /** Occasion lists open from «أذكار أخرى», restart on each opening and are not on the tab. */
    val isOccasion: Boolean = false
) {
    val isBuiltIn: Boolean get() = builtInKey != null
    val isPerPrayer: Boolean get() = builtInKey == BuiltInListKeys.AFTER_PRAYER
}

/**
 * One dhikr in a list, with built-in content and the user's edits already merged.
 *
 * Only [text] and [target] always have a value. [virtue], [reference], [hadiths], [levels] and
 * [sectionKey] are absent when unknown, and the UI draws nothing for them.
 */
data class ListItem(
    val id: Long,
    val position: Int,
    val sectionKey: String?,
    /** The built-in dhikr this item shows, or null for a dhikr the user wrote. */
    val dhikrId: String?,
    /** Short name for lists (edit screen, library); the start of [text] for the user's own athkar. */
    val title: String,
    val text: String,
    /** English meaning of [text], or null when there is none. */
    val translation: String?,
    /** How many times in total (the user may have changed it). Always >= 1. */
    val target: Int,
    val virtue: String?,
    val virtueEn: String?,
    val reference: String?,
    val hadiths: List<Hadith>,
    /** Reward levels that fit inside [target], ascending. Empty = ordinary dhikr. */
    val levels: List<RewardLevel>,
    /** Empty = shown after every prayer (only meaningful in the after-prayer list). */
    val prayers: Set<AthkarPrayer>,
    /** [reference] as the English collection names it. */
    val referenceEn: String? = null,
    /** What to show without a virtue; null for the user's own athkar, which get none. */
    val virtueDefault: VirtueDefault? = null,
    /** When to say it, if its note says so (e.g. «عند الرجوع من السفر»). */
    val occasion: Moment? = null,
    /** The occasion list it comes from (e.g. «بعد الأكل»), shown when it is read in another list. */
    val sourceOccasion: Moment? = null,
    val sourceListKey: String? = null,
    val translationFrom: List<TranslationSource> = emptyList()
) {
    val isCustom: Boolean get() = dhikrId == null

    fun appliesTo(prayer: AthkarPrayer?): Boolean =
        prayer == null || prayers.isEmpty() || prayer in prayers
}
