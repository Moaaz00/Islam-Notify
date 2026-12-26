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
        "IslamNotify/unknown (Android; QiblaMap; noor.3la.noorcontact@gmail.com)"

    /** Building-level zoom suitable for aligning Qibla against surrounding rooftops and streets. */
    const val DEFAULT_ZOOM: Double = 17.5

    /** Trial neighborhood-level starting zoom (~300–500 m across) for Manual Map exploration. */
    const val MANUAL_MAP_INITIAL_ZOOM: Double = 15.8

    /** Closer building-level zoom toggle target inside Manual Map. */
    const val MANUAL_MAP_CLOSE_ZOOM: Double = 17.5

    /** Wide fallback zoom when no user coordinate is available yet. */
    const val MANUAL_MAP_FALLBACK_ZOOM: Double = 4.5

    /** Supported camera zoom bounds matching OpenFreeMap vector tile coverage. */
    const val MIN_ZOOM: Double = 1.0
    const val MAX_ZOOM: Double = 20.0

    /** Runtime GeoJSON source ID for the drifted GPS dot in Pan/Pin mode. */
    const val GPS_DOT_SOURCE_ID: String = "qibla-gps-dot-source"

    /** Runtime GeoJSON source ID for the true-meter GPS accuracy polygon halo in Pan/Pin mode. */
    const val GPS_HALO_SOURCE_ID: String = "qibla-gps-halo-source"

    /** Runtime layer ID for the GPS accuracy halo fill polygon in Pan/Pin mode. */
    const val GPS_HALO_LAYER_ID: String = "qibla-gps-halo-layer"

    /** Runtime layer ID for the GPS accuracy halo border line in Pan/Pin mode. */
    const val GPS_HALO_LINE_LAYER_ID: String = "qibla-gps-halo-line-layer"

    /** Runtime layer ID for the blue GPS dot circle in Pan/Pin mode. */
    const val GPS_DOT_LAYER_ID: String = "qibla-gps-dot-layer"

    /** Runtime GeoJSON source/layer IDs for Manual Map coordinate-bound markers & uncertainty polygon. */
    const val MANUAL_GPS_UNCERTAINTY_SOURCE_ID: String = "qibla-manual-gps-uncertainty-source"
    const val MANUAL_GPS_UNCERTAINTY_FILL_LAYER_ID: String = "qibla-manual-gps-uncertainty-fill"
    const val MANUAL_GPS_UNCERTAINTY_LINE_LAYER_ID: String = "qibla-manual-gps-uncertainty-line"
    const val MANUAL_MARKERS_SOURCE_ID: String = "qibla-manual-markers-source"
    const val MANUAL_MARKERS_SAVED_LAYER_ID: String = "qibla-manual-markers-saved"
    const val MANUAL_MARKERS_SESSION_LAYER_ID: String = "qibla-manual-markers-session"
    const val MANUAL_MARKERS_GPS_LAYER_ID: String = "qibla-manual-markers-gps"
    const val MANUAL_MARKERS_LANDMARK_HALO_LAYER_ID: String = "qibla-manual-markers-landmark-halo"
    const val MANUAL_MARKERS_LANDMARK_LAYER_ID: String = "qibla-manual-markers-landmark"
    const val MANUAL_MARKERS_LANDMARK_DOT_LAYER_ID: String = "qibla-manual-markers-landmark-dot"
    const val MANUAL_SELECTED_ROAD_SOURCE_ID: String = "qibla-manual-selected-road-source"
    const val MANUAL_SELECTED_ROAD_LAYER_ID: String = "qibla-manual-selected-road-layer"
    const val MANUAL_HOUSENUMBER_LAYER_ID: String = "qibla-manual-housenumber-layer"
    const val MANUAL_BUILDING_OUTLINE_LAYER_ID: String = "qibla-manual-building-outline-layer"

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
        return "IslamNotify/$sanitizedVersion (Android; QiblaMap; noor.3la.noorcontact@gmail.com)"
    }

    /**
     * Returns the attribution string that must be rendered visibly when map tiles are shown.
     */
    fun requiredAttributionFor(): String = OPENFREEMAP_ATTRIBUTION
}
