package com.islamnotify.athkar

import com.islamnotify.athkar.data.AthkarContentParser
import com.islamnotify.athkar.domain.model.BuiltInListKeys
import com.islamnotify.athkar.domain.model.ListKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Guards the shipped asset: a malformed entry would silently disappear from the app. */
class ShippedContentTest {

    private val result = AthkarContentParser.parse(
        File("src/main/assets/athkar/athkar.json").readText(Charsets.UTF_8)
    )
    private val content = result.content

    @Test
    fun parsesWithoutDroppingAnything() {
        assertEquals(emptyList<String>(), result.problems)
    }

    @Test
    fun hasTheFiveDailyListsInOrder() {
        assertEquals(
            listOf(
                BuiltInListKeys.MORNING, BuiltInListKeys.EVENING, BuiltInListKeys.AFTER_PRAYER,
                BuiltInListKeys.SLEEP, BuiltInListKeys.WAKING
            ),
            content.dailyLists.map { it.key }
        )
        content.lists.forEach { assertTrue("${it.key} is empty", it.items.isNotEmpty()) }
    }

    @Test
    fun occasionListsHaveAGroupAndUniqueKeys() {
        val occasions = content.lists.filter { it.kind == ListKind.OCCASION }
        assertTrue("no occasion lists", occasions.isNotEmpty())
        occasions.forEach { assertNotNull("${it.key} has no group", it.group) }
        assertEquals(content.lists.size, content.lists.map { it.key }.toSet().size)
        // Every occasion list is reachable from the «أذكار أخرى» screen.
        assertEquals(occasions.map { it.key }.toSet(), content.occasionGroups.flatMap { it.second }.map { it.key }.toSet())
    }

    @Test
    fun noLiteralDefaultVirtueAndNoInvisibleCharacters() {
        val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF\\u00A0]")
        content.lists.forEach { list ->
            list.items.forEach { item ->
                // «ذكر طيب» comes from the app's own string, so the content never repeats it.
                assertTrue("${list.key}/${item.dhikrId}", item.virtue?.trim() != "ذكر طيب")
                val text = item.text ?: content.athkar.getValue(item.dhikrId).text
                assertTrue("${list.key}/${item.dhikrId} has an invisible character", !invisible.containsMatchIn(text))
            }
        }
    }

    @Test
    fun englishLinksAreHttps() {
        content.athkar.values.forEach { dhikr ->
            dhikr.hadiths.mapNotNull { it.link }.forEach { assertTrue("${dhikr.id}: $it", it.startsWith("https://")) }
            dhikr.translationFrom.mapNotNull { it.link }.forEach { assertTrue("${dhikr.id}: $it", it.startsWith("https://")) }
        }
    }

    @Test
    fun everyItemHasTextAndAValidCount() {
        content.lists.forEach { list ->
            list.items.forEach { item ->
                val text = item.text ?: content.athkar.getValue(item.dhikrId).text
                assertTrue("${list.key}/${item.dhikrId} has no text", text.isNotBlank())
                assertTrue("${list.key}/${item.dhikrId} count", item.count >= 1)
                item.levels.zipWithNext().forEach { (a, b) -> assertTrue(a.count < b.count) }
                if (item.levels.isNotEmpty()) assertEquals(item.levels.last().count, item.count)
            }
        }
    }

    @Test
    fun salawatDefaultsMatchEachList() {
        val defaults = content.lists.mapNotNull { list ->
            content.item(list.key, "as_salat_ala_an_nabi")?.let { list.key to it.count }
        }.toMap()
        assertEquals(mapOf("morning" to 10, "evening" to 10, "misc.worry" to 10, "tasabih.all" to 100), defaults)
    }

    @Test
    fun onlyTheTahlilHasRewardLevels() {
        val tiered = content.lists.flatMap { l -> l.items.filter { it.levels.isNotEmpty() }.map { l.key } }
        assertEquals(listOf(BuiltInListKeys.MORNING, BuiltInListKeys.EVENING), tiered)
    }
}
