package com.islamnotify.athkar

import com.islamnotify.athkar.data.AthkarContentParser
import com.islamnotify.athkar.domain.model.BuiltInListKeys
import org.junit.Assert.assertEquals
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
            content.lists.map { it.key }
        )
        content.lists.forEach { assertTrue("${it.key} is empty", it.items.isNotEmpty()) }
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
    fun onlyTheTahlilHasRewardLevels() {
        val tiered = content.lists.flatMap { l -> l.items.filter { it.levels.isNotEmpty() }.map { l.key } }
        assertEquals(listOf(BuiltInListKeys.MORNING, BuiltInListKeys.EVENING), tiered)
    }
}
