package com.islamnotify.qibla.data.location

import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Single bundled offline city record loaded from `assets/qibla_cities.json`.
 */
@Serializable
data class OfflineCity(
    val name: String,
    val nameAr: String,
    val country: String,
    val countryAr: String = "",
    val lat: Double,
    val lng: Double,
)

/**
 * Pure-Kotlin matcher over bundled global/regional cities used when the platform `Geocoder`
 * is absent, offline, times out, or returns no results.
 */
object OfflineCityMatcher {
    const val DEFAULT_MAX_RESULTS: Int = 5
    const val DEFAULT_REVERSE_MAX_DISTANCE_KM: Double = 150.0

    private val json = Json { ignoreUnknownKeys = true }

    private val arabicDiacriticsRegex = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u0640]")
    private val apostropheRegex = Regex("['’]+")
    private val separatorPunctuationRegex = Regex("[\\-.,]+")
    private val whitespaceRegex = Regex("\\s+")
    private val queryAliases: Map<String, String> = mapOf(
        "makkah" to "mecca",
        "madinah" to "medina",
        "medinah" to "medina",
        "al madinah" to "medina",
        "usa" to "united states",
        "us" to "united states",
        "uk" to "united kingdom",
        "united arab emirates" to "uae",
        "emirates" to "uae",
        "ksa" to "saudi arabia",
        "al quds" to "jerusalem",
        "quds" to "jerusalem",
    )

    /** Parses bundled JSON text into validated [OfflineCity] entries. Returns empty on malformed input. */
    fun parseCitiesJson(jsonText: String): List<OfflineCity> = try {
        json.decodeFromString<List<OfflineCity>>(jsonText).filter { city ->
            city.name.isNotBlank() && GeoPoint(city.lat, city.lng).isValid()
        }
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    /**
     * Case-insensitive substring matcher across English & Arabic city names and country/region names.
     *
     * Ranks exact city name matches before prefix matches, then substring matches, then country
     * matches.
     */
    fun match(
        cities: List<OfflineCity>,
        query: String,
        limit: Int = DEFAULT_MAX_RESULTS,
        preferArabic: Boolean = false,
    ): List<QiblaSearchResult> {
        val baseNormQuery = normalize(query)
        if (baseNormQuery.isEmpty() || limit <= 0) return emptyList()
        val normQuery = queryAliases[baseNormQuery] ?: baseNormQuery

        val queryHasArabic = containsArabic(query)

        return cities.mapIndexedNotNull { index, city ->
            val normEnName = normalize(city.name)
            val normArName = normalize(city.nameAr)
            val normEnCountry = normalize(city.country)
            val normArCountry = normalize(city.countryAr)
            val normEnFull = "$normEnName, $normEnCountry"
            val normArFull = "$normArName, $normArCountry"

            val rank = when {
                normEnName == normQuery || normArName == normQuery -> 0
                normEnName.startsWith(normQuery) || normArName.startsWith(normQuery) -> 1
                normEnName.contains(normQuery) || normArName.contains(normQuery) -> 2
                normEnCountry.startsWith(normQuery) || normArCountry.startsWith(normQuery) -> 3
                normEnCountry.contains(normQuery) || normArCountry.contains(normQuery) ||
                    normEnFull.contains(normQuery) || normArFull.contains(normQuery) -> 4
                else -> return@mapIndexedNotNull null
            }

            val useArabicDisplay = (preferArabic || queryHasArabic) && city.nameAr.isNotBlank()
            val displayName = if (useArabicDisplay) city.nameAr else city.name
            val displayRegion = if (useArabicDisplay) {
                city.countryAr.takeIf { it.isNotBlank() } ?: city.country.takeIf { it.isNotBlank() }
            } else {
                city.country.takeIf { it.isNotBlank() }
            }

            RankedMatch(
                rank = rank,
                nameLength = displayName.length,
                originalIndex = index,
                result = QiblaSearchResult(
                    name = displayName,
                    region = displayRegion,
                    point = GeoPoint(city.lat, city.lng),
                    isOfflineFallback = true,
                ),
            )
        }
            .sortedWith(compareBy<RankedMatch>({ it.rank }, { it.nameLength }, { it.originalIndex }))
            .take(limit)
            .map { it.result }
    }

    /**
     * Finds the nearest bundled city within [maxDistanceKm] of [point], returning its localized
     * display name (Arabic when [preferArabic] is true and available, otherwise English) or `null`
     * if [point] is invalid, [cities] is empty, or no city is within [maxDistanceKm].
     */
    fun findNearestCity(
        cities: List<OfflineCity>,
        point: GeoPoint,
        maxDistanceKm: Double = DEFAULT_REVERSE_MAX_DISTANCE_KM,
        preferArabic: Boolean = false,
    ): String? {
        if (!point.isValid() || cities.isEmpty() || !maxDistanceKm.isFinite() || maxDistanceKm <= 0.0) {
            return null
        }
        var bestCity: OfflineCity? = null
        var bestDistanceKm = Double.POSITIVE_INFINITY
        for (city in cities) {
            val cityPoint = GeoPoint(city.lat, city.lng)
            if (!cityPoint.isValid()) continue
            val dist = AngleMath.haversineDistanceKm(point, cityPoint)
            if (dist <= maxDistanceKm && dist < bestDistanceKm) {
                bestDistanceKm = dist
                bestCity = city
            }
        }
        val winner = bestCity ?: return null
        val useArabic = preferArabic && winner.nameAr.isNotBlank()
        return (if (useArabic) winner.nameAr else winner.name).trim().takeIf { it.isNotEmpty() }
    }

    /** Normalizes Latin case, punctuation, and common Arabic letter/diacritic variants for forgiving matching. */
    internal fun normalize(text: String): String {
        val stripped = text
            .trim()
            .replace(arabicDiacriticsRegex, "")
            .replace(apostropheRegex, "")
            .replace(separatorPunctuationRegex, " ")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace(whitespaceRegex, " ")
            .trim()
        return stripped.lowercase(Locale.ROOT)
    }

    private fun containsArabic(text: String): Boolean =
        text.any { ch -> ch in '\u0600'..'\u06FF' || ch in '\u0750'..'\u077F' }

    private data class RankedMatch(
        val rank: Int,
        val nameLength: Int,
        val originalIndex: Int,
        val result: QiblaSearchResult,
    )
}
