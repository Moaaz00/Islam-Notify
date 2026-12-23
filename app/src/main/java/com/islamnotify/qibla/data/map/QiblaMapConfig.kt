package com.islamnotify.qibla.data.map

/**
 * Shared constants and compliance metadata for the MapLibre Qibla integration layer.
 *
 * v1 uses OpenFreeMap street/building vector tiles only.
 */
object QiblaMapConfig {
    /** OpenFreeMap Liberty vector style URL (no API key required). */
    const val OPENFREEMAP_LIBERTY_STYLE_URL: String =
        "https://tiles.openfreemap.org/styles/liberty"

    /** Required attribution text for OpenFreeMap / OpenMapTiles / OpenStreetMap data. */
    const val OPENFREEMAP_ATTRIBUTION: String =
        "© OpenFreeMap © OpenMapTiles Data from OpenStreetMap"

    /** MapLibre ambient tile cache cap (50 MB). */
    const val AMBIENT_CACHE_SIZE_BYTES: Long = 50L * 1024L * 1024L

    /** Default fallback User-Agent when package version cannot be resolved. */
    const val DEFAULT_USER_AGENT: String =
        "IslamNotify/unknown (Android; QiblaMap; +https://islamnotify.app)"

    /** Building-level zoom suitable for aligning Qibla against surrounding rooftops and streets. */
    const val DEFAULT_ZOOM: Double = 17.5

    /** Supported camera zoom bounds matching OpenFreeMap vector tile coverage. */
    const val MIN_ZOOM: Double = 1.0
    const val MAX_ZOOM: Double = 20.0

    /** Runtime GeoJSON source ID for the drifted GPS dot and accuracy halo in Pan/Pin mode. */
    const val GPS_DOT_SOURCE_ID: String = "qibla-gps-dot-source"

    /** Runtime layer ID for the GPS accuracy halo circle in Pan/Pin mode. */
    const val GPS_HALO_LAYER_ID: String = "qibla-gps-halo-layer"

    /** Runtime layer ID for the blue GPS dot circle in Pan/Pin mode. */
    const val GPS_DOT_LAYER_ID: String = "qibla-gps-dot-layer"

    /** Minimum interval between consecutive `moveCamera` calls during continuous sensor updates (~20 fps). */
    const val DEFAULT_CAMERA_THROTTLE_MS: Long = 50L

    /**
     * Builds an ASCII-safe application `User-Agent` header identifying IslamNotify to tile servers.
     */
    fun buildUserAgent(versionName: String?): String {
        val sanitizedVersion = versionName
            ?.trim()
            ?.filter { it in '!'..'~' && it != ' ' }
            ?.takeIf { it.isNotEmpty() }
            ?: "unknown"
        return "IslamNotify/$sanitizedVersion (Android; QiblaMap; +https://islamnotify.app)"
    }

    /**
     * Returns the attribution string that must be rendered visibly when map tiles are shown.
     */
    fun requiredAttributionFor(): String = OPENFREEMAP_ATTRIBUTION
}
