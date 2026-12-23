package com.islamnotify.qibla.data.map

/**
 * Active visual base layer for the Qibla map lens.
 */
enum class MapLayerStyle {
    /** Vector street map tiles from OpenFreeMap Liberty (eligible for standard caching / offline packs). */
    STREET_VECTOR,

    /**
     * Hybrid satellite imagery from Esri World Imagery rendered beneath vector labels.
     *
     * **Compliance notice:** Esri World Imagery is strictly **online-only**. It must never be
     * bulk-downloaded, exported, or included in any `OfflineRegion`, and callers must display
     * [QiblaMapConfig.ESRI_ATTRIBUTION] visibly whenever this style is active.
     */
    SATELLITE_ONLINE_ONLY,
}

/**
 * Shared constants and compliance metadata for the MapLibre Qibla integration layer.
 */
object QiblaMapConfig {
    /** OpenFreeMap Liberty vector style URL (no API key required). */
    const val OPENFREEMAP_LIBERTY_STYLE_URL: String =
        "https://tiles.openfreemap.org/styles/liberty"

    /** Required attribution text for OpenFreeMap / OpenMapTiles / OpenStreetMap data. */
    const val OPENFREEMAP_ATTRIBUTION: String =
        "© OpenFreeMap © OpenMapTiles Data from OpenStreetMap"

    /**
     * Esri World Imagery XYZ raster tile template.
     *
     * Note the `{z}/{y}/{x}` axis order (ArcGIS REST convention — `y` before `x`).
     * Strictly online-only; do NOT include in offline packs.
     */
    const val ESRI_WORLD_IMAGERY_TILE_URL: String =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"

    /** Required visible attribution text whenever [MapLayerStyle.SATELLITE_ONLINE_ONLY] is active. */
    const val ESRI_ATTRIBUTION: String =
        "Powered by Esri — Source: Esri, Maxar, Earthstar Geographics, and the GIS User Community"

    /** MapLibre ambient tile cache cap (50 MB). */
    const val AMBIENT_CACHE_SIZE_BYTES: Long = 50L * 1024L * 1024L

    /** Default fallback User-Agent when package version cannot be resolved. */
    const val DEFAULT_USER_AGENT: String =
        "IslamNotify/unknown (Android; QiblaMap; +https://islamnotify.app)"

    /** Building-level zoom suitable for aligning Qibla against surrounding rooftops and streets. */
    const val DEFAULT_ZOOM: Double = 17.5

    /** Supported camera zoom bounds matching OpenFreeMap and Esri imagery coverage. */
    const val MIN_ZOOM: Double = 1.0
    const val MAX_ZOOM: Double = 20.0

    /** ArcGIS World Imagery standard raster tile size in pixels. */
    const val ESRI_TILE_SIZE_PX: Int = 256

    /** Maximum native zoom advertised for Esri World Imagery (MapLibre overzooms cleanly to [MAX_ZOOM]). */
    const val ESRI_MAX_NATIVE_ZOOM: Float = 19f

    /** Runtime source ID for the online-only Esri World Imagery raster overlay. */
    const val ESRI_SOURCE_ID: String = "qibla-esri-world-imagery-source"

    /** Runtime layer ID for the online-only Esri World Imagery raster overlay. */
    const val ESRI_LAYER_ID: String = "qibla-esri-world-imagery-layer"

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
     * Returns the attribution string that must be rendered visibly for [layerStyle].
     */
    fun requiredAttributionFor(layerStyle: MapLayerStyle): String = when (layerStyle) {
        MapLayerStyle.STREET_VECTOR -> OPENFREEMAP_ATTRIBUTION
        MapLayerStyle.SATELLITE_ONLINE_ONLY ->
            "$ESRI_ATTRIBUTION | $OPENFREEMAP_ATTRIBUTION"
    }
}
