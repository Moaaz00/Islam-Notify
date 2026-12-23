package com.islamnotify.qibla.data.map

import com.islamnotify.qibla.domain.model.LocationFix
import java.util.Locale
import kotlin.math.cos
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Point

/**
 * Runtime style helpers for Arabic-first labels and the optional online-only Esri satellite layer.
 *
 * **Arabic RTL shaping:** MapLibre Native Android 13.8.1 bundles HarfBuzz (`HBShaper`) and ICU
 * (`u_shapeArabic_61`) directly inside `libmaplibre.so`, so contextual Arabic letter shaping and
 * right-to-left BiDi layout work natively without an external RTL plugin.
 *
 * **Esri World Imagery compliance:** Esri imagery added by [setSatelliteLayerEnabled] is strictly
 * **online-only**. Never bulk-download, cache in an offline pack, or create an `OfflineRegion`
 * from a style containing [QiblaMapConfig.ESRI_SOURCE_ID]. Always display
 * [QiblaMapConfig.ESRI_ATTRIBUTION] visibly whenever [MapLayerStyle.SATELLITE_ONLINE_ONLY] is
 * active.
 */
object QiblaMapStyleHelper {
    /** Returns `true` when [locale]'s language is Arabic (`"ar"`). */
    fun isArabicLocale(locale: Locale = Locale.getDefault()): Boolean =
        locale.language.equals("ar", ignoreCase = true)

    /**
     * Applies [layerStyle] and label language preferences to a loaded [style].
     *
     * @param originalTextFields Optional cache storing each modified symbol layer's original
     *   `text-field` expression so toggling [preferArabicLabels] back to `false` restores the
     *   style's exact original expressions without reloading the style JSON.
     */
    fun applyStylePreferences(
        style: Style,
        layerStyle: MapLayerStyle,
        preferArabicLabels: Boolean = isArabicLocale(),
        originalTextFields: MutableMap<String, Expression>? = null,
    ) {
        setSatelliteLayerEnabled(
            style = style,
            enabled = layerStyle == MapLayerStyle.SATELLITE_ONLINE_ONLY,
        )
        applyArabicLabelPreference(
            style = style,
            preferArabicLabels = preferArabicLabels,
            originalTextFields = originalTextFields,
        )
    }

    /**
     * Dynamically applies or restores Arabic-first `coalesce(get("name:ar"), get("name"))` labels
     * on text-bearing [SymbolLayer]s, skipping icon-only arrows and highway/route shield layers.
     */
    fun applyArabicLabelPreference(
        style: Style,
        preferArabicLabels: Boolean = isArabicLocale(),
        originalTextFields: MutableMap<String, Expression>? = null,
    ) {
        val arabicCoalesce = Expression.coalesce(
            Expression.get("name:ar"),
            Expression.get("name"),
        )
        for (layer in style.layers) {
            if (layer !is SymbolLayer) continue
            val textField = layer.textField
            val existingExpression = if (!textField.isNull && textField.isExpression) {
                textField.expression
            } else {
                null
            }
            val shouldOverride = shouldOverrideSymbolLayer(
                layerId = layer.id,
                hasTextField = !textField.isNull,
                expressionString = existingExpression?.toString(),
            )
            if (!shouldOverride) continue

            if (preferArabicLabels) {
                if (originalTextFields != null && existingExpression != null) {
                    originalTextFields.putIfAbsent(layer.id, existingExpression)
                }
                layer.setProperties(PropertyFactory.textField(arabicCoalesce))
            } else {
                val original = originalTextFields?.get(layer.id)
                if (original != null) {
                    layer.setProperties(PropertyFactory.textField(original))
                }
            }
        }
    }

    /**
     * Adds or removes the **online-only** Esri World Imagery [RasterSource] and [RasterLayer]
     * beneath the style's first [SymbolLayer] so road/POI/place labels remain readable on top
     * (hybrid satellite view).
     *
     * Idempotent: calling repeatedly with the same [enabled] value is a safe no-op.
     *
     * **Compliance reminder:** Do not create offline packs while this source is attached, and
     * display [QiblaMapConfig.ESRI_ATTRIBUTION] visibly while enabled.
     */
    fun setSatelliteLayerEnabled(style: Style, enabled: Boolean) {
        if (enabled) {
            if (style.getSource(QiblaMapConfig.ESRI_SOURCE_ID) == null) {
                val tileSet = TileSet("2.2.0", QiblaMapConfig.ESRI_WORLD_IMAGERY_TILE_URL).apply {
                    attribution = QiblaMapConfig.ESRI_ATTRIBUTION
                    minZoom = 0f
                    maxZoom = QiblaMapConfig.ESRI_MAX_NATIVE_ZOOM
                }
                val rasterSource = RasterSource(
                    QiblaMapConfig.ESRI_SOURCE_ID,
                    tileSet,
                    QiblaMapConfig.ESRI_TILE_SIZE_PX,
                )
                style.addSource(rasterSource)
            }

            if (style.getLayer(QiblaMapConfig.ESRI_LAYER_ID) == null) {
                val rasterLayer = RasterLayer(
                    QiblaMapConfig.ESRI_LAYER_ID,
                    QiblaMapConfig.ESRI_SOURCE_ID,
                )
                val firstSymbolId = findFirstSymbolLayerId(style.layers)
                if (firstSymbolId != null) {
                    style.addLayerBelow(rasterLayer, firstSymbolId)
                } else {
                    style.addLayer(rasterLayer)
                }
            }
        } else {
            if (style.getLayer(QiblaMapConfig.ESRI_LAYER_ID) != null) {
                style.removeLayer(QiblaMapConfig.ESRI_LAYER_ID)
            }
            if (style.getSource(QiblaMapConfig.ESRI_SOURCE_ID) != null) {
                style.removeSource(QiblaMapConfig.ESRI_SOURCE_ID)
            }
        }
    }

    /**
     * Adds, updates, or removes the drifted blue GPS dot + meter-scaled accuracy halo inside the
     * map (used in Pan/Pin mode so users can see how far indoor GPS drifted from their building).
     */
    fun setGpsDot(
        style: Style,
        gpsFix: LocationFix?,
        visible: Boolean,
    ) {
        if (!visible || gpsFix == null || !gpsFix.point.isValid()) {
            if (style.getLayer(QiblaMapConfig.GPS_DOT_LAYER_ID) != null) {
                style.removeLayer(QiblaMapConfig.GPS_DOT_LAYER_ID)
            }
            if (style.getLayer(QiblaMapConfig.GPS_HALO_LAYER_ID) != null) {
                style.removeLayer(QiblaMapConfig.GPS_HALO_LAYER_ID)
            }
            if (style.getSource(QiblaMapConfig.GPS_DOT_SOURCE_ID) != null) {
                style.removeSource(QiblaMapConfig.GPS_DOT_SOURCE_ID)
            }
            return
        }

        val geoPoint = Point.fromLngLat(gpsFix.point.longitude, gpsFix.point.latitude)
        val existingSource = style.getSourceAs<GeoJsonSource>(QiblaMapConfig.GPS_DOT_SOURCE_ID)
        if (existingSource != null) {
            existingSource.setGeoJson(geoPoint)
        } else {
            style.addSource(GeoJsonSource(QiblaMapConfig.GPS_DOT_SOURCE_ID, geoPoint))
        }

        val accuracyMeters = gpsFix.accuracyMeters
            ?.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(5f, 2_000f)
            ?: 0f
        val metersPerPixelAtZ20 = (156543.03392 * cos(Math.toRadians(gpsFix.point.latitude)) / (1 shl 20))
            .coerceAtLeast(1e-4)
        val radiusAtZ20 = (accuracyMeters / metersPerPixelAtZ20).toFloat().coerceIn(8f, 240f)
        val radiusAtZ0 = (radiusAtZ20 / (1 shl 20).toFloat()).coerceAtLeast(0f)

        val haloRadiusExpr = Expression.interpolate(
            Expression.exponential(2.0),
            Expression.zoom(),
            Expression.stop(0.0, radiusAtZ0),
            Expression.stop(20.0, radiusAtZ20),
        )

        val existingHalo = style.getLayerAs<CircleLayer>(QiblaMapConfig.GPS_HALO_LAYER_ID)
        if (existingHalo != null) {
            existingHalo.setProperties(
                PropertyFactory.circleRadius(haloRadiusExpr),
                PropertyFactory.circleOpacity(if (accuracyMeters > 0f) 0.18f else 0f),
                PropertyFactory.circleStrokeOpacity(if (accuracyMeters > 0f) 0.42f else 0f),
            )
        } else {
            style.addLayer(
                CircleLayer(QiblaMapConfig.GPS_HALO_LAYER_ID, QiblaMapConfig.GPS_DOT_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(haloRadiusExpr),
                    PropertyFactory.circleColor("#1A73E8"),
                    PropertyFactory.circleOpacity(if (accuracyMeters > 0f) 0.18f else 0f),
                    PropertyFactory.circleStrokeWidth(1.2f),
                    PropertyFactory.circleStrokeColor("#1A73E8"),
                    PropertyFactory.circleStrokeOpacity(if (accuracyMeters > 0f) 0.42f else 0f),
                    PropertyFactory.circlePitchAlignment("map"),
                ),
            )
        }

        if (style.getLayer(QiblaMapConfig.GPS_DOT_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(QiblaMapConfig.GPS_DOT_LAYER_ID, QiblaMapConfig.GPS_DOT_SOURCE_ID).withProperties(
                    PropertyFactory.circleRadius(7f),
                    PropertyFactory.circleColor("#1A73E8"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.circlePitchAlignment("map"),
                ),
            )
        }
    }

    /**
     * Pure predicate determining whether a symbol layer's `text-field` should be localized to
     * Arabic-first labels.
     *
     * Skips layers with no text field (e.g., one-way road arrows) and route/highway shield layers
     * referencing `ref` codes.
     */
    internal fun shouldOverrideSymbolLayer(
        layerId: String,
        hasTextField: Boolean,
        expressionString: String?,
    ): Boolean {
        if (!hasTextField) return false
        val idLower = layerId.lowercase(Locale.ROOT)
        if (idLower.contains("shield") || idLower.contains("arrow")) return false
        if (expressionString != null && REF_TOKEN_REGEX.containsMatchIn(expressionString)) {
            return false
        }
        return true
    }

    /**
     * Returns the ID of the lowest [SymbolLayer] in [layers], or `null` if none exists.
     */
    internal fun findFirstSymbolLayerId(layers: List<Layer>): String? =
        layers.firstOrNull { it is SymbolLayer }?.id

    private val REF_TOKEN_REGEX = Regex("""["']ref["']""")
}
