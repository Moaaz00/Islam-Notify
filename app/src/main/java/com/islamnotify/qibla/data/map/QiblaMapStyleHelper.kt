package com.islamnotify.qibla.data.map

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.util.Log
import com.islamnotify.common.AppUtils.getLocalizedContext
import com.islamnotify.qibla.domain.math.AngleMath
import com.islamnotify.qibla.domain.model.GeoPoint
import com.islamnotify.qibla.domain.model.LocationFix
import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

/**
 * Runtime style helpers for Arabic-first labels and the Pan/Pin GPS dot overlay.
 *
 * **Arabic RTL shaping:** MapLibre Native Android 13.8.1 bundles HarfBuzz (`HBShaper`) and ICU
 * (`u_shapeArabic_61`) directly inside `libmaplibre.so`, so contextual Arabic letter shaping and
 * right-to-left BiDi layout work natively without an external RTL plugin.
 */
object QiblaMapStyleHelper {
    /** Returns `true` when [locale]'s language is Arabic (`"ar"`). */
    fun isArabicLocale(locale: Locale = Locale.getDefault()): Boolean =
        locale.language.equals("ar", ignoreCase = true)

    /** Returns `true` when the app's localized [context] language is Arabic (`"ar"`). */
    fun isArabicLocale(context: Context): Boolean =
        isArabicLocale(context.getLocalizedContext().resources.configuration.locales[0])

    /**
     * Applies label language preferences to a loaded [style].
     *
     * @param originalTextFields Optional cache storing each modified symbol layer's original
     *   `text-field` expression so toggling [preferArabicLabels] back to `false` restores the
     *   style's exact original expressions without reloading the style JSON.
     */
    fun applyStylePreferences(
        style: Style,
        preferArabicLabels: Boolean = isArabicLocale(),
        originalTextFields: MutableMap<String, Expression>? = null,
    ) {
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
     * Adds, updates, or removes the drifted blue GPS dot and true-meter geographic accuracy polygon
     * inside the map (used in Pan/Pin mode so coarse fixes honestly show their real uncertainty).
     */
    fun setGpsDot(
        style: Style,
        gpsFix: LocationFix?,
        visible: Boolean,
    ) {
        if (!visible || gpsFix == null || !gpsFix.point.isValid()) {
            style.removeLayer(QiblaMapConfig.GPS_DOT_LAYER_ID)
            style.removeLayer(QiblaMapConfig.GPS_HALO_LINE_LAYER_ID)
            style.removeLayer(QiblaMapConfig.GPS_HALO_LAYER_ID)
            style.removeSource(QiblaMapConfig.GPS_DOT_SOURCE_ID)
            style.removeSource(QiblaMapConfig.GPS_HALO_SOURCE_ID)
            return
        }

        val accuracyMeters = gpsFix.accuracyMeters
            ?.takeIf { it.isFinite() && it > 0f }
            ?.toDouble()
        val ringPoints = if (accuracyMeters != null) {
            computeGeographicCircleRing(gpsFix.point, accuracyMeters, segments = 64)
                .map { Point.fromLngLat(it.longitude, it.latitude) }
        } else {
            emptyList()
        }

        if (ringPoints.size >= 4) {
            val polygon = Polygon.fromLngLats(listOf(ringPoints))
            val existingHaloSrc = style.getSourceAs<GeoJsonSource>(QiblaMapConfig.GPS_HALO_SOURCE_ID)
            if (existingHaloSrc != null) {
                existingHaloSrc.setGeoJson(polygon)
            } else {
                style.addSource(GeoJsonSource(QiblaMapConfig.GPS_HALO_SOURCE_ID, polygon))
            }
            val hasDotLayer = style.getLayer(QiblaMapConfig.GPS_DOT_LAYER_ID) != null
            if (style.getLayer(QiblaMapConfig.GPS_HALO_LAYER_ID) == null) {
                val haloFill = FillLayer(
                    QiblaMapConfig.GPS_HALO_LAYER_ID,
                    QiblaMapConfig.GPS_HALO_SOURCE_ID,
                ).withProperties(
                    PropertyFactory.fillColor("#1A73E8"),
                    PropertyFactory.fillOpacity(0.18f),
                )
                if (hasDotLayer) {
                    style.addLayerBelow(haloFill, QiblaMapConfig.GPS_DOT_LAYER_ID)
                } else {
                    style.addLayer(haloFill)
                }
            }
            if (style.getLayer(QiblaMapConfig.GPS_HALO_LINE_LAYER_ID) == null) {
                val haloLine = LineLayer(
                    QiblaMapConfig.GPS_HALO_LINE_LAYER_ID,
                    QiblaMapConfig.GPS_HALO_SOURCE_ID,
                ).withProperties(
                    PropertyFactory.lineColor("#1A73E8"),
                    PropertyFactory.lineOpacity(0.42f),
                    PropertyFactory.lineWidth(1.2f),
                )
                if (hasDotLayer) {
                    style.addLayerBelow(haloLine, QiblaMapConfig.GPS_DOT_LAYER_ID)
                } else {
                    style.addLayer(haloLine)
                }
            }
        } else {
            style.removeLayer(QiblaMapConfig.GPS_HALO_LINE_LAYER_ID)
            style.removeLayer(QiblaMapConfig.GPS_HALO_LAYER_ID)
            style.removeSource(QiblaMapConfig.GPS_HALO_SOURCE_ID)
        }

        val geoPoint = Point.fromLngLat(gpsFix.point.longitude, gpsFix.point.latitude)
        val existingSource = style.getSourceAs<GeoJsonSource>(QiblaMapConfig.GPS_DOT_SOURCE_ID)
        if (existingSource != null) {
            existingSource.setGeoJson(geoPoint)
        } else {
            style.addSource(GeoJsonSource(QiblaMapConfig.GPS_DOT_SOURCE_ID, geoPoint))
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
     * Pure spherical destination sampling of a WGS-84 geographic circle ring in **real meters**
     * (never distorted by zoom-20 screen-pixel clamping).
     */
    internal fun computeGeographicCircleRing(
        center: GeoPoint,
        radiusMeters: Double,
        segments: Int = 64,
    ): List<GeoPoint> {
        if (!center.isValid() || !radiusMeters.isFinite() || radiusMeters <= 0.0 || segments < 3) {
            return emptyList()
        }
        val earthRadiusMeters = 6_371_008.8
        val angularDistance = radiusMeters / earthRadiusMeters
        val lat1 = Math.toRadians(center.latitude)
        val lon1 = Math.toRadians(center.longitude)
        val sinLat1 = sin(lat1)
        val cosLat1 = cos(lat1)
        val sinD = sin(angularDistance)
        val cosD = cos(angularDistance)

        val ring = ArrayList<GeoPoint>(segments + 1)
        for (i in 0..segments) {
            val bearing = 2.0 * Math.PI * (i % segments) / segments
            val sinLat2 = (sinLat1 * cosD + cosLat1 * sinD * cos(bearing)).coerceIn(-1.0, 1.0)
            val lat2 = asin(sinLat2)
            val lon2 = lon1 + atan2(sin(bearing) * sinD * cosLat1, cosD - sinLat1 * sinLat2)
            val degLat = Math.toDegrees(lat2).coerceIn(-90.0, 90.0)
            // Keep longitudes continuous relative to center so antimeridian rings never jump 360°.
            val degLon = center.longitude + AngleMath.normalizeSignedDegrees(Math.toDegrees(lon2) - center.longitude)
            ring.add(GeoPoint(degLat, degLon))
        }
        return ring
    }

    /**
     * Renders coordinate-bound markers and a true-meter GPS uncertainty polygon inside Manual Map.
     * Unknown accuracy never draws a fake zero-radius certainty ring. Coincident markers share one
     * combined visual anchor.
     */
    fun setManualMapMarkers(
        style: Style,
        gpsFix: LocationFix?,
        savedPin: GeoPoint?,
        sessionOverride: GeoPoint?,
        landmarkPoint: GeoPoint? = null,
    ) {
        // 1. Meter-accurate GPS uncertainty polygon
        val accuracyMeters = gpsFix?.accuracyMeters
            ?.takeIf { it.isFinite() && it > 0f }
            ?.toDouble()
        val ringPoints = if (gpsFix != null && gpsFix.point.isValid() && accuracyMeters != null) {
            computeGeographicCircleRing(gpsFix.point, accuracyMeters, segments = 64)
                .map { Point.fromLngLat(it.longitude, it.latitude) }
        } else {
            emptyList()
        }
        if (ringPoints.size >= 4) {
            val polygon = Polygon.fromLngLats(listOf(ringPoints))
            val existingPolySrc = style.getSourceAs<GeoJsonSource>(QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_SOURCE_ID)
            if (existingPolySrc != null) {
                existingPolySrc.setGeoJson(polygon)
            } else {
                style.addSource(GeoJsonSource(QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_SOURCE_ID, polygon))
            }
            if (style.getLayer(QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_FILL_LAYER_ID) == null) {
                style.addLayer(
                    FillLayer(
                        QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_FILL_LAYER_ID,
                        QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_SOURCE_ID,
                    ).withProperties(
                        PropertyFactory.fillColor("#1A73E8"),
                        PropertyFactory.fillOpacity(0.14f),
                    ),
                )
            }
            if (style.getLayer(QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_LINE_LAYER_ID) == null) {
                style.addLayer(
                    LineLayer(
                        QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_LINE_LAYER_ID,
                        QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_SOURCE_ID,
                    ).withProperties(
                        PropertyFactory.lineColor("#1A73E8"),
                        PropertyFactory.lineOpacity(0.45f),
                        PropertyFactory.lineWidth(1.5f),
                    ),
                )
            }
        } else {
            style.removeLayer(QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_LINE_LAYER_ID)
            style.removeLayer(QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_FILL_LAYER_ID)
            style.removeSource(QiblaMapConfig.MANUAL_GPS_UNCERTAINTY_SOURCE_ID)
        }

        // 2. Coordinate-bound markers (GPS, saved pin, session override, optional landmark L)
        val features = mutableListOf<Feature>()
        fun addMarker(point: GeoPoint?, kind: String) {
            if (point == null || !point.isValid()) return
            features += Feature.fromGeometry(Point.fromLngLat(point.longitude, point.latitude)).apply {
                addStringProperty("kind", kind)
            }
        }
        addMarker(gpsFix?.point, "gps")
        addMarker(savedPin, "saved")
        addMarker(sessionOverride, "session")
        addMarker(landmarkPoint, "landmark")

        if (features.isEmpty()) {
            style.removeLayer(QiblaMapConfig.MANUAL_MARKERS_LANDMARK_DOT_LAYER_ID)
            style.removeLayer(QiblaMapConfig.MANUAL_MARKERS_LANDMARK_LAYER_ID)
            style.removeLayer(QiblaMapConfig.MANUAL_MARKERS_LANDMARK_HALO_LAYER_ID)
            style.removeLayer(QiblaMapConfig.MANUAL_MARKERS_SESSION_LAYER_ID)
            style.removeLayer(QiblaMapConfig.MANUAL_MARKERS_SAVED_LAYER_ID)
            style.removeLayer(QiblaMapConfig.MANUAL_MARKERS_GPS_LAYER_ID)
            style.removeSource(QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID)
            return
        }

        val collection = FeatureCollection.fromFeatures(features)
        val existingSrc = style.getSourceAs<GeoJsonSource>(QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID)
        if (existingSrc != null) {
            existingSrc.setGeoJson(collection)
        } else {
            style.addSource(GeoJsonSource(QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID, collection))
        }

        if (style.getLayer(QiblaMapConfig.MANUAL_MARKERS_SAVED_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(
                    QiblaMapConfig.MANUAL_MARKERS_SAVED_LAYER_ID,
                    QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID,
                ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("saved")))
                    .withProperties(
                        PropertyFactory.circleRadius(9f),
                        PropertyFactory.circleColor("#3E7347"),
                        PropertyFactory.circleStrokeWidth(2.5f),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circlePitchAlignment("map"),
                    ),
            )
        }
        if (style.getLayer(QiblaMapConfig.MANUAL_MARKERS_SESSION_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(
                    QiblaMapConfig.MANUAL_MARKERS_SESSION_LAYER_ID,
                    QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID,
                ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("session")))
                    .withProperties(
                        PropertyFactory.circleRadius(9f),
                        PropertyFactory.circleColor("#B57414"),
                        PropertyFactory.circleStrokeWidth(2.5f),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circlePitchAlignment("map"),
                    ),
            )
        }
        if (style.getLayer(QiblaMapConfig.MANUAL_MARKERS_GPS_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(
                    QiblaMapConfig.MANUAL_MARKERS_GPS_LAYER_ID,
                    QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID,
                ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("gps")))
                    .withProperties(
                        PropertyFactory.circleRadius(6.5f),
                        PropertyFactory.circleColor("#1A73E8"),
                        PropertyFactory.circleStrokeWidth(2.2f),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circlePitchAlignment("map"),
                    ),
            )
        }
        if (style.getLayer(QiblaMapConfig.MANUAL_MARKERS_LANDMARK_HALO_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(
                    QiblaMapConfig.MANUAL_MARKERS_LANDMARK_HALO_LAYER_ID,
                    QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID,
                ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("landmark")))
                    .withProperties(
                        PropertyFactory.circleRadius(18f),
                        PropertyFactory.circleColor("#FFEFB4"),
                        PropertyFactory.circleOpacity(0.28f),
                        PropertyFactory.circleStrokeWidth(4.5f),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circlePitchAlignment("map"),
                    ),
            )
        }
        if (style.getLayer(QiblaMapConfig.MANUAL_MARKERS_LANDMARK_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(
                    QiblaMapConfig.MANUAL_MARKERS_LANDMARK_LAYER_ID,
                    QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID,
                ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("landmark")))
                    .withProperties(
                        PropertyFactory.circleRadius(17f),
                        PropertyFactory.circleColor("#000000"),
                        PropertyFactory.circleOpacity(0f),
                        PropertyFactory.circleStrokeWidth(2.6f),
                        PropertyFactory.circleStrokeColor("#B36B00"),
                        PropertyFactory.circlePitchAlignment("map"),
                    ),
            )
        }
        if (style.getLayer(QiblaMapConfig.MANUAL_MARKERS_LANDMARK_DOT_LAYER_ID) == null) {
            style.addLayer(
                CircleLayer(
                    QiblaMapConfig.MANUAL_MARKERS_LANDMARK_DOT_LAYER_ID,
                    QiblaMapConfig.MANUAL_MARKERS_SOURCE_ID,
                ).withFilter(Expression.eq(Expression.get("kind"), Expression.literal("landmark")))
                    .withProperties(
                        PropertyFactory.circleRadius(3.8f),
                        PropertyFactory.circleColor("#B36B00"),
                        PropertyFactory.circleStrokeWidth(1.4f),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circlePitchAlignment("map"),
                    ),
            )
        }
    }

    /**
     * Applies Manual Map readability enhancements idempotently after each style load.
     *
     * Missing layers degrade gracefully to the base style:
     * - Hides `FillExtrusionLayer` (`building-3d`) so 3D walls never obscure roads or alleys.
     * - Extends flat building footprints past zoom 14 with clear fill + subtle outline.
     * - Strengthens halos on road-name layers for legibility without forcing overlap.
     * - Adds restrained high-zoom house numbers when a vector source provides them.
     * - Preserves one-way arrows, shields, native text shaping, and attribution.
     */
    fun applyManualMapStyle(
        style: Style,
        preferArabicLabels: Boolean = isArabicLocale(),
        originalTextFields: MutableMap<String, Expression>? = null,
    ) {
        applyArabicLabelPreference(
            style = style,
            preferArabicLabels = preferArabicLabels,
            originalTextFields = originalTextFields,
        )

        var flatBuildingSourceId: String? = null
        var flatBuildingSourceLayer: String? = null
        var flatBuildingLayerId: String? = null
        var referenceTextFont: Array<String>? = null

        for (layer in style.layers) {
            val idLower = layer.id.lowercase(Locale.ROOT)
            when (layer) {
                is FillExtrusionLayer -> {
                    if (idLower.contains("building")) {
                        layer.setProperties(PropertyFactory.visibility(Property.NONE))
                    }
                }
                is FillLayer -> {
                    if (idLower.contains("building") && !idLower.contains("outline")) {
                        // Liberty's flat building layer ends at z14; keep flat footprints visible at all close zooms.
                        layer.maxZoom = 24f
                        layer.setProperties(
                            PropertyFactory.fillColor("#E2DDD3"),
                            PropertyFactory.fillOutlineColor("#B8B0A0"),
                            PropertyFactory.fillOpacity(0.92f),
                        )
                        if (flatBuildingSourceId == null && layer.sourceLayer.isNotBlank()) {
                            flatBuildingSourceId = layer.sourceId
                            flatBuildingSourceLayer = layer.sourceLayer
                            flatBuildingLayerId = layer.id
                        }
                    }
                }
                is LineLayer -> {
                    if (idLower.contains("road_minor") || idLower.contains("road_service") || idLower.contains("road_living")) {
                        layer.setProperties(PropertyFactory.lineOpacity(1.0f))
                    }
                }
                is SymbolLayer -> {
                    if (idLower.contains("highway-name") || idLower.contains("road_name") || idLower.contains("road-name")) {
                        if (referenceTextFont == null) {
                            val tf = layer.textFont
                            if (!tf.isNull && tf.value != null && tf.value!!.isNotEmpty()) {
                                referenceTextFont = tf.value
                            }
                        }
                        layer.setProperties(
                            PropertyFactory.textHaloColor("#FFFFFF"),
                            PropertyFactory.textHaloWidth(2.0f),
                            PropertyFactory.textAllowOverlap(false),
                        )
                    }
                }
            }
        }

        // Crisp subtle outline layer directly ABOVE flat buildings if a source layer exists.
        if (flatBuildingSourceId != null &&
            flatBuildingSourceLayer != null &&
            style.getLayer(QiblaMapConfig.MANUAL_BUILDING_OUTLINE_LAYER_ID) == null &&
            style.getSource(flatBuildingSourceId) != null
        ) {
            val outline = LineLayer(
                QiblaMapConfig.MANUAL_BUILDING_OUTLINE_LAYER_ID,
                flatBuildingSourceId,
            ).apply {
                setSourceLayer(flatBuildingSourceLayer)
                minZoom = 14f
                setProperties(
                    PropertyFactory.lineColor("#9F9582"),
                    PropertyFactory.lineWidth(0.85f),
                    PropertyFactory.lineOpacity(0.9f),
                )
            }
            if (flatBuildingLayerId != null) {
                style.addLayerAbove(outline, flatBuildingLayerId)
            } else {
                val firstSymbolId = findFirstSymbolLayerId(style.layers)
                if (firstSymbolId != null) style.addLayerBelow(outline, firstSymbolId)
                else style.addLayer(outline)
            }
        }

        // Restrained high-zoom house numbers where available in the vector source (reuse Liberty's font stack!).
        val vectorSource = style.sources.filterIsInstance<VectorSource>().firstOrNull()
        if (vectorSource != null && style.getLayer(QiblaMapConfig.MANUAL_HOUSENUMBER_LAYER_ID) == null) {
            val resolvedFont = referenceTextFont ?: arrayOf("Noto Sans Regular")
            val houseLayer = SymbolLayer(
                QiblaMapConfig.MANUAL_HOUSENUMBER_LAYER_ID,
                vectorSource.id,
            ).apply {
                setSourceLayer("housenumber")
                minZoom = 16.5f
                setProperties(
                    PropertyFactory.textField(Expression.get("housenumber")),
                    PropertyFactory.textFont(resolvedFont),
                    PropertyFactory.textSize(10.5f),
                    PropertyFactory.textColor("#5D584F"),
                    PropertyFactory.textHaloColor("#FFFFFF"),
                    PropertyFactory.textHaloWidth(1.4f),
                    PropertyFactory.textAllowOverlap(false),
                    PropertyFactory.textIgnorePlacement(false),
                )
            }
            style.addLayer(houseLayer)
        }
    }

    /**
     * Highlights (or clears) a single tapped road segment in Manual Map exploration.
     */
    fun setSelectedRoadHighlight(style: Style, feature: Feature?) {
        if (feature == null) {
            style.removeLayer(QiblaMapConfig.MANUAL_SELECTED_ROAD_LAYER_ID)
            style.removeSource(QiblaMapConfig.MANUAL_SELECTED_ROAD_SOURCE_ID)
            return
        }
        val collection = FeatureCollection.fromFeature(feature)
        val existingSrc = style.getSourceAs<GeoJsonSource>(QiblaMapConfig.MANUAL_SELECTED_ROAD_SOURCE_ID)
        if (existingSrc != null) {
            existingSrc.setGeoJson(collection)
        } else {
            style.addSource(GeoJsonSource(QiblaMapConfig.MANUAL_SELECTED_ROAD_SOURCE_ID, collection))
        }
        if (style.getLayer(QiblaMapConfig.MANUAL_SELECTED_ROAD_LAYER_ID) == null) {
            val highlight = LineLayer(
                QiblaMapConfig.MANUAL_SELECTED_ROAD_LAYER_ID,
                QiblaMapConfig.MANUAL_SELECTED_ROAD_SOURCE_ID,
            ).withProperties(
                PropertyFactory.lineColor("#2F6F4E"),
                PropertyFactory.lineWidth(5.5f),
                PropertyFactory.lineOpacity(0.75f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
            val markerLayer = style.getLayer(QiblaMapConfig.MANUAL_MARKERS_SAVED_LAYER_ID)
            if (markerLayer != null) {
                style.addLayerBelow(highlight, markerLayer.id)
            } else {
                style.addLayer(highlight)
            }
        }
    }

    /**
     * Queries rendered road features directly beneath [screenPoint].
     * Uses only the feature's own verified name — never borrows a parallel road's label.
     */
    fun queryRoadFeatureAtScreenPoint(
        map: MapLibreMap,
        style: Style,
        screenPoint: PointF,
        preferArabic: Boolean,
        hitRadiusPx: Float = 18f,
    ): Pair<Feature, String?>? {
        val roadLayerIds = style.layers
            .filter { layer ->
                val id = layer.id.lowercase(Locale.ROOT)
                (layer is LineLayer || layer is SymbolLayer) &&
                    (id.contains("road") || id.contains("highway") || id.contains("bridge") || id.contains("tunnel")) &&
                    !id.contains("shield") &&
                    !id.contains("arrow") &&
                    id != QiblaMapConfig.MANUAL_SELECTED_ROAD_LAYER_ID
            }
            .map { it.id }
            .toTypedArray()
        if (roadLayerIds.isEmpty()) return null

        val box = RectF(
            screenPoint.x - hitRadiusPx,
            screenPoint.y - hitRadiusPx,
            screenPoint.x + hitRadiusPx,
            screenPoint.y + hitRadiusPx,
        )
        val features = map.queryRenderedFeatures(box, *roadLayerIds)
        val best = features.firstOrNull { !extractRoadName(it, preferArabic).isNullOrBlank() }
            ?: features.firstOrNull()
            ?: return null
        return best to extractRoadName(best, preferArabic)
    }

    /** Extracts a verified road display name from a single feature's properties (or null if unnamed). */
    internal fun extractRoadName(feature: Feature, preferArabic: Boolean): String? {
        val props = if (preferArabic) {
            listOf("name:ar", "name", "name:en")
        } else {
            listOf("name:en", "name", "name:ar")
        }
        for (key in props) {
            if (!feature.hasProperty(key)) continue
            val value = try {
                feature.getStringProperty(key)?.trim()
            } catch (_: Throwable) {
                null
            }
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }

    /**
     * Debug-only aggregate feature-count check separating loaded source features from rendered
     * features across `building`, `housenumber`, `transportation`, `transportation_name`, and `poi`.
     * Never logs coordinates, street names, or addresses.
     */
    fun logDebugViewportCounts(map: MapLibreMap, style: Style, isDebugBuild: Boolean) {
        if (!isDebugBuild) return
        val vectorSource = style.sources.filterIsInstance<VectorSource>().firstOrNull() ?: return
        val sourceLayers = listOf("building", "housenumber", "transportation", "transportation_name", "poi")
        val counts = StringBuilder()
        for (sl in sourceLayers) {
            val sourceCount = try {
                vectorSource.querySourceFeatures(arrayOf(sl), null).size
            } catch (_: Throwable) {
                -1
            }
            val matchingRenderedIds = style.layers
                .filter { layer ->
                    val layerSl = when (layer) {
                        is FillLayer -> layer.sourceLayer
                        is FillExtrusionLayer -> layer.sourceLayer
                        is LineLayer -> layer.sourceLayer
                        is SymbolLayer -> layer.sourceLayer
                        is CircleLayer -> layer.sourceLayer
                        else -> ""
                    }
                    layerSl == sl
                }
                .map { it.id }
                .toTypedArray()
            val renderedCount = if (matchingRenderedIds.isNotEmpty()) {
                try {
                    val vp = RectF(0f, 0f, map.width.toFloat(), map.height.toFloat())
                    map.queryRenderedFeatures(vp, *matchingRenderedIds).size
                } catch (_: Throwable) {
                    -1
                }
            } else {
                0
            }
            if (counts.isNotEmpty()) counts.append(", ")
            counts.append("$sl(src=$sourceCount,ren=$renderedCount)")
        }
        Log.d("QiblaMapCounts", counts.toString())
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
