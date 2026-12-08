package com.islamnotify.athkar

import com.islamnotify.athkar.data.AthkarContentParser
import com.islamnotify.athkar.data.ItemEntity
import com.islamnotify.athkar.data.ItemMerger
import com.islamnotify.athkar.domain.model.AthkarPrayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentAndMergeTest {

    private val json = """
    {
      "version": 1,
      "athkar": [
        { "id": "tahlil", "title": "لا إله إلا الله", "text": "لا إله إلا الله وحده",
          "hadiths": [ { "text": "حديث", "source": "مسلم" }, { } ] },
        { "id": "plain", "text": "سبحان الله" },
        { "id": "broken" }
      ],
      "lists": [
        { "key": "morning", "nameAr": "أذكار الصباح", "nameEn": "Morning",
          "sections": [ { "key": "other", "nameAr": "أخرى", "nameEn": "Other" } ],
          "items": [
            { "dhikr": "tahlil", "count": 100, "section": "other", "levels": [
                { "count": 100, "virtue": "v100", "reference": "r100" },
                { "count": 10, "virtue": "v10", "reference": "r10" } ] },
            { "dhikr": "plain", "section": "nope", "virtue": "  ", "reference": "ref" },
            { "dhikr": "missing", "count": 3 }
          ] },
        { "key": "after_prayer", "items": [
            { "dhikr": "tahlil", "text": "يحيي ويميت", "count": 10, "prayers": ["fajr", "maghrib", "bogus"] } ] }
      ]
    }
    """.trimIndent()

    private val result = AthkarContentParser.parse(json)
    private val content = result.content

    private fun entity(listKey: String?, dhikr: String?, target: Int, text: String? = null) = ItemEntity(
        id = 7, listId = 1, position = 0, sectionKey = null, sourceListKey = listKey, dhikrId = dhikr,
        customText = text, customVirtue = null, customReference = null, target = target
    )

    @Test
    fun parserDropsInvalidEntriesAndKeepsOptionalFieldsAbsent() {
        assertEquals(setOf("tahlil", "plain"), content.athkar.keys)
        assertEquals(2, content.list("morning")!!.items.size)
        assertTrue(result.problems.any { "broken" in it || "athkar[2]" in it })
        assertTrue(result.problems.any { "missing" in it })
        val plain = content.item("morning", "plain")!!
        assertEquals(1, plain.count) // no count → 1
        assertNull(plain.virtue)     // blank → absent
        assertNull(plain.sectionKey) // unknown section → none
        assertEquals("سبحان الله", content.athkar["plain"]!!.title) // no title → text
        assertEquals(1, content.athkar["tahlil"]!!.hadiths.size)     // empty hadith dropped
    }

    @Test
    fun levelsAreSortedAndPrayersParsed() {
        val tahlil = content.item("morning", "tahlil")!!
        assertEquals(listOf(10, 100), tahlil.levels.map { it.count })
        val after = content.item("after_prayer", "tahlil")!!
        assertEquals(setOf(AthkarPrayer.FAJR, AthkarPrayer.MAGHRIB), after.prayers)
        assertEquals("يحيي ويميت", after.text)
    }

    @Test
    fun mergeUsesTheListsOwnVersion() {
        val morning = ItemMerger.merge(entity("morning", "tahlil", 100), content)!!
        assertEquals(listOf(10, 100), morning.levels.map { it.count })
        assertNull(morning.virtue) // levels carry the virtues

        val after = ItemMerger.merge(entity("after_prayer", "tahlil", 10), content)!!
        assertEquals("يحيي ويميت", after.text)
        assertTrue(after.levels.isEmpty())
    }

    @Test
    fun editedTargetTrimsLevels() {
        // Target 50: only the 10 level fits, then a plain final stage.
        assertEquals(listOf(10), ItemMerger.merge(entity("morning", "tahlil", 50), content)!!.levels.map { it.count })
        // Target exactly 10: no step left; the 10 reward becomes the plain virtue.
        val ten = ItemMerger.merge(entity("morning", "tahlil", 10), content)!!
        assertTrue(ten.levels.isEmpty())
        assertEquals("v10", ten.virtue)
        // Below every level: earns none of them.
        val five = ItemMerger.merge(entity("morning", "tahlil", 5), content)!!
        assertTrue(five.levels.isEmpty())
        assertNull(five.virtue)
    }

    @Test
    fun customAndMissingItems() {
        val custom = ItemMerger.merge(entity(null, null, 3, text = "  يا مقلب القلوب  "), content)!!
        assertEquals("يا مقلب القلوب", custom.text)
        assertNull(custom.virtue)
        assertNull(custom.reference)
        assertTrue(custom.isCustom)
        assertNull(ItemMerger.merge(entity(null, null, 3, text = "   "), content))
        assertNull(ItemMerger.merge(entity("morning", "gone", 3), content))
        // Dropped from that list but the dhikr still exists: fall back to the bare dhikr.
        assertNotNull(ItemMerger.merge(entity("sleep", "plain", 1), content))
    }
}
