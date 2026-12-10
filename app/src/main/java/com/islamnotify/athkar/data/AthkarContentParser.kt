package com.islamnotify.athkar.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.islamnotify.athkar.domain.model.AthkarContent
import com.islamnotify.athkar.domain.model.AthkarPrayer
import com.islamnotify.athkar.domain.model.BuiltInItem
import com.islamnotify.athkar.domain.model.BuiltInList
import com.islamnotify.athkar.domain.model.BuiltInSection
import com.islamnotify.athkar.domain.model.Dhikr
import com.islamnotify.athkar.domain.model.Hadith
import com.islamnotify.athkar.domain.model.ListGroup
import com.islamnotify.athkar.domain.model.ListKind
import com.islamnotify.athkar.domain.model.Moment
import com.islamnotify.athkar.domain.model.RewardLevel
import com.islamnotify.athkar.domain.model.TranslationSource
import com.islamnotify.athkar.domain.model.VirtueDefault

/**
 * Parses `assets/athkar/athkar.json`. Optional fields that are missing or blank become null/empty.
 * Required fields (ids, texts, list keys) that are missing make the whole entry invalid: an athkar
 * entry without text is dropped, and a list item pointing at an unknown dhikr is dropped, so one bad
 * entry never takes the feature down. [problems] collects what was dropped for crash breadcrumbs.
 */
object AthkarContentParser {

    class Result(val content: AthkarContent, val problems: List<String>)

    fun parse(json: String): Result {
        val problems = mutableListOf<String>()
        val root = JsonParser.parseString(json).asJsonObject

        val athkar = LinkedHashMap<String, Dhikr>()
        root.array("athkar").forEachIndexed { index, element ->
            val obj = element.asObjectOrNull()
            val id = obj?.string("id")
            val text = obj?.string("text")
            if (obj == null || id == null || text == null) {
                problems += "athkar[$index] has no id or text"
                return@forEachIndexed
            }
            athkar[id] = Dhikr(
                id = id,
                title = obj.string("title") ?: text.take(TITLE_LENGTH),
                text = text,
                translation = obj.string("translation"),
                hadiths = obj.array("hadiths").mapNotNull { it.asObjectOrNull()?.toHadith() }
                    .filterNot { it.isEmpty },
                translationFrom = obj.array("translationFrom").mapNotNull { element ->
                    val source = element.asObjectOrNull() ?: return@mapNotNull null
                    source.string("name")?.let { TranslationSource(it, source.string("link")) }
                }
            )
        }

        val lists = root.array("lists").mapIndexedNotNull { index, element ->
            val obj = element.asObjectOrNull()
            val key = obj?.string("key")
            if (obj == null || key == null) {
                problems += "lists[$index] has no key"
                return@mapIndexedNotNull null
            }
            val sections = obj.array("sections").mapNotNull { it.asObjectOrNull()?.toSection() }
            val sectionKeys = sections.map { it.key }.toSet()
            val items = obj.array("items").mapIndexedNotNull { i, itemElement ->
                val item = itemElement.asObjectOrNull()?.toItem(sectionKeys)
                when {
                    item == null -> {
                        problems += "$key.items[$i] is malformed"
                        null
                    }
                    item.dhikrId !in athkar -> {
                        problems += "$key.items[$i] points at unknown dhikr ${item.dhikrId}"
                        null
                    }
                    else -> item
                }
            }
            val kind = if (obj.string("kind") == "occasion") ListKind.OCCASION else ListKind.DAILY
            val group = obj.get("group")?.asObjectOrNull()?.let { g ->
                g.string("key")?.let { ListGroup(it, g.string("nameAr") ?: it, g.string("nameEn") ?: it) }
            }
            if (kind == ListKind.OCCASION && group == null) problems += "$key is an occasion list without a group"
            BuiltInList(
                key = key,
                nameAr = obj.string("nameAr") ?: key,
                nameEn = obj.string("nameEn") ?: key,
                sections = sections,
                items = items,
                kind = kind,
                group = group
            )
        }
        return Result(AthkarContent(athkar, lists), problems)
    }

    private fun JsonObject.toHadith() = Hadith(
        text = string("text"),
        narrator = string("narrator"),
        source = string("source"),
        grade = string("grade"),
        sourceEn = string("sourceEn"),
        link = string("link"),
        similarWording = bool("similar"),
        otherSource = bool("otherSource"),
        machineTranslation = bool("machine")
    )

    private fun JsonObject.toSection(): BuiltInSection? {
        val key = string("key") ?: return null
        return BuiltInSection(key, string("nameAr") ?: key, string("nameEn") ?: key)
    }

    private fun JsonObject.toItem(sectionKeys: Set<String>): BuiltInItem? {
        val dhikrId = string("dhikr") ?: return null
        val levels = array("levels").mapNotNull { level ->
            val obj = level.asObjectOrNull() ?: return@mapNotNull null
            val count = obj.int("count")?.takeIf { it >= 1 } ?: return@mapNotNull null
            RewardLevel(count, obj.string("virtue"), obj.string("virtueEn"), obj.string("reference"))
        }.distinctBy { it.count }.sortedBy { it.count }
        val count = int("count")?.takeIf { it >= 1 } ?: levels.lastOrNull()?.count ?: 1
        return BuiltInItem(
            dhikrId = dhikrId,
            text = string("text"),
            translation = string("translation"),
            count = maxOf(count, levels.lastOrNull()?.count ?: 1),
            sectionKey = string("section")?.takeIf { it in sectionKeys },
            prayers = array("prayers").mapNotNull { p ->
                p.takeIf { it.isJsonPrimitive }?.asString?.let(AthkarPrayer::fromKey)
            }.toSet(),
            virtue = string("virtue"),
            virtueEn = string("virtueEn"),
            reference = string("reference"),
            referenceEn = string("referenceEn"),
            virtueDefault = if (string("virtueDefault") == "dua") VirtueDefault.DUA else VirtueDefault.DHIKR,
            occasion = get("occasion")?.asObjectOrNull()?.let { o -> o.string("ar")?.let { Moment(it, o.string("en")) } },
            // A single level carries no "smaller count first" step: treat it as an ordinary dhikr.
            levels = if (levels.size >= 2) levels else emptyList()
        ).let { item ->
            if (levels.size == 1 && item.virtue == null) {
                item.copy(virtue = levels[0].virtue, virtueEn = levels[0].virtueEn, reference = item.reference ?: levels[0].reference)
            } else item
        }
    }

    private fun JsonElement.asObjectOrNull(): JsonObject? = takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.array(name: String): JsonArray =
        get(name)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.bool(name: String): Boolean =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false

    private fun JsonObject.int(name: String): Int? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt

    private const val TITLE_LENGTH = 40
}
