package com.islamnotify.athkar

import com.islamnotify.athkar.data.AthkarContentParser
import com.islamnotify.athkar.data.ItemEntity
import com.islamnotify.athkar.data.ItemMerger
import com.islamnotify.athkar.domain.model.ListKind
import com.islamnotify.athkar.domain.model.Moment
import com.islamnotify.athkar.domain.model.VirtueDefault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Occasion lists, moment lines, English sources and the default virtue (athkar.json version 2). */
class OccasionContentTest {

    private val json = """
    {
      "version": 2,
      "athkar": [
        { "id": "travel_going", "text": "الله أكبر", "translation": "Allah is the Most Great",
          "translationFrom": [ { "name": "Sahih Muslim 1342", "link": "https://sunnah.com/muslim:1342" }, { "link": "x" } ],
          "hadiths": [
            { "text": "حديث", "source": "صحيح مسلم 1342", "sourceEn": "Sahih Muslim 1342",
              "link": "https://sunnah.com/muslim:1342", "similar": true },
            { "sourceEn": "Sunan Abi Dawud 2599", "otherSource": true, "machine": true } ] },
        { "id": "after_eating", "text": "الحمد لله الذي أطعمني" }
      ],
      "lists": [
        { "key": "morning", "nameAr": "أذكار الصباح", "nameEn": "Morning", "items": [ { "dhikr": "after_eating" } ] },
        { "key": "misc.travel", "kind": "occasion", "nameAr": "دعاء السفر", "nameEn": "Travel",
          "group": { "key": "misc", "nameAr": "أذكار متفرقة", "nameEn": "Other occasions" },
          "items": [
            { "dhikr": "travel_going", "virtueDefault": "dua", "reference": "صحيح مسلم 1342",
              "referenceEn": "Sahih Muslim 1342", "occasion": { "ar": "عند الذهاب للسفر", "en": "Setting out" } } ] },
        { "key": "food.after_eating", "kind": "occasion", "nameAr": "بعد الأكل", "nameEn": "After eating",
          "group": { "key": "food", "nameAr": "أذكار الطعام", "nameEn": "Food" },
          "items": [ { "dhikr": "after_eating", "virtue": "غفر له" } ] },
        { "key": "lost", "kind": "occasion", "nameAr": "?", "items": [ { "dhikr": "after_eating" } ] }
      ]
    }
    """.trimIndent()

    private val result = AthkarContentParser.parse(json)
    private val content = result.content

    private fun entity(listKey: String?, dhikr: String, target: Int = 1) = ItemEntity(
        id = 1, listId = 9, position = 0, sectionKey = null, sourceListKey = listKey, dhikrId = dhikr,
        customText = null, customVirtue = null, customReference = null, target = target
    )

    @Test
    fun listsAreSplitIntoDailyAndOccasionGroups() {
        assertEquals(listOf("morning"), content.dailyLists.map { it.key })
        assertEquals(ListKind.OCCASION, content.list("misc.travel")!!.kind)
        // Groups in shipped order; an occasion list without a group is reported and left out.
        assertEquals(listOf("misc", "food"), content.occasionGroups.map { it.first.key })
        assertTrue(result.problems.any { "lost" in it })
    }

    @Test
    fun itemCarriesMomentReferenceEnAndDefault() {
        val item = content.item("misc.travel", "travel_going")!!
        assertEquals(Moment("عند الذهاب للسفر", "Setting out"), item.occasion)
        assertEquals("Sahih Muslim 1342", item.referenceEn)
        assertEquals(VirtueDefault.DUA, item.virtueDefault)
        assertEquals(VirtueDefault.DHIKR, content.item("morning", "after_eating")!!.virtueDefault)
    }

    @Test
    fun hadithEnglishFieldsAndTranslationSources() {
        val dhikr = content.athkar.getValue("travel_going")
        val (first, second) = dhikr.hadiths
        assertEquals("https://sunnah.com/muslim:1342", first.link)
        assertTrue(first.similarWording)
        assertFalse(first.otherSource)
        // A hadith with only its English source is kept (it is a row in the sheet).
        assertEquals("Sunan Abi Dawud 2599", second.sourceEn)
        assertTrue(second.otherSource && second.machineTranslation)
        // A source without a name is dropped.
        assertEquals(listOf("Sahih Muslim 1342"), dhikr.translationFrom.map { it.name })
    }

    @Test
    fun mergedItemKnowsItsOccasionOnlyFromOccasionLists() {
        val travel = ItemMerger.merge(entity("misc.travel", "travel_going"), content)!!
        assertEquals("Sahih Muslim 1342", travel.referenceEn)
        assertEquals(VirtueDefault.DUA, travel.virtueDefault)
        assertEquals("misc.travel", travel.sourceListKey)
        assertEquals(Moment("دعاء السفر", "Travel"), travel.sourceOccasion)
        assertEquals(1, travel.translationFrom.size)

        val eating = ItemMerger.merge(entity("food.after_eating", "after_eating"), content)!!
        assertEquals(Moment("بعد الأكل", "After eating"), eating.sourceOccasion)
        assertNull(eating.occasion)

        // From a daily list: no occasion title.
        assertNull(ItemMerger.merge(entity("morning", "after_eating"), content)!!.sourceOccasion)
    }

    @Test
    fun usersOwnAthkarGetNoDefaultVirtue() {
        val custom = ItemMerger.merge(
            ItemEntity(
                id = 2, listId = 9, position = 0, sectionKey = null, sourceListKey = null, dhikrId = null,
                customText = "دعاء", customVirtue = null, customReference = null, target = 1
            ),
            content
        )!!
        assertNull(custom.virtueDefault)
        assertNull(custom.sourceOccasion)
    }
}
