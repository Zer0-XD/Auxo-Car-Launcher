package com.zero.dashflow

import android.graphics.Bitmap
import android.graphics.Color
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Each style has a day and a night palette; the night one is used after sunset. */
enum class MapStyle(
    val label: String,
    val day: MapPalette,
    val night: MapPalette,
    val puck: Int,
) {
    /** Neon coast: pale streets, hot pink motorways. */
    VICE(
        "Vice",
        MapPalette(
            land = "#F7EADB", water = "#4CC7DC", park = "#B5DFAE", building = "#EBD5C5",
            path = "#D8C2B2", street = "#FFFFFF", main = "#FFB98F", motorway = "#FF5493",
            casing = "#CF9C88", text = "#38183C",
        ),
        MapPalette(
            land = "#14112B", water = "#0C4566", park = "#143F3E", building = "#272149",
            path = "#3B3560", street = "#6F69A0", main = "#E6D3F7", motorway = "#FF4F9E",
            casing = "#090716", text = "#FFFFFF",
        ),
        R.drawable.puck_vice,
    ),
    CLASSIC(
        "Classic",
        MapPalette(
            land = "#EDEEF0", water = "#9FCBEC", park = "#C6E2BF", building = "#DFE1E4",
            path = "#CDD0D4", street = "#FFFFFF", main = "#FFDF87", motorway = "#FFA73A",
            casing = "#B4B8BE", text = "#1F2329",
        ),
        MapPalette(
            land = "#11151A", water = "#15304A", park = "#172C20", building = "#1E242B",
            path = "#39404A", street = "#616A77", main = "#BAC3CF", motorway = "#F0B04A",
            casing = "#07090B", text = "#FFFFFF",
        ),
        R.drawable.puck_classic,
    ),

    /** Inked survey map: roads drawn dark on parchment, or in gold on leather at night. */
    FRONTIER(
        "Frontier",
        MapPalette(
            land = "#DECDA6", water = "#9DB3AE", park = "#C2C08C", building = "#C8B288",
            path = "#B29A70", street = "#9C7F54", main = "#6B4226", motorway = "#8F2A1C",
            casing = "#EFE3C4", text = "#24140A", halo = "#F6ECD2", ink = true,
        ),
        MapPalette(
            land = "#251D16", water = "#2A3A39", park = "#30331F", building = "#362C20",
            path = "#4E402D", street = "#84704D", main = "#DBBB7C", motorway = "#D65F40",
            casing = "#120D09", text = "#FFF1CF", halo = "#120D09", ink = true,
        ),
        R.drawable.puck_frontier,
    );

    fun palette(night: Boolean) = if (night) this.night else day
}

/** Restyles the OpenFreeMap "dark" style. Layers that style lacks are skipped. */
class MapPalette(
    private val land: String,
    private val water: String,
    private val park: String,
    private val building: String,
    private val path: String,
    private val street: String,
    private val main: String,
    private val motorway: String,
    private val casing: String,
    private val text: String,
    private val halo: String = land,
    private val ink: Boolean = false,
) {
    fun apply(style: Style, buildings3d: Boolean, detailed: Boolean) {
        style.getLayer("background")?.setProperties(backgroundColor(color(land)))
        if (ink) {
            style.addImage("paper", paper())
            style.getLayer("background")?.setProperties(backgroundPattern("paper"))
        }
        fill(
            style, land, "landuse_residential", "landcover_ice_shelf", "landcover_glacier",
            "road_area_pier",
        )
        // Flat town areas would cover the paper grain.
        if (ink) style.getLayer("landuse_residential")?.setProperties(fillOpacity(0f))
        fill(style, water, "water")
        fill(style, park, "landcover_wood", "landuse_park")
        fill(style, building, "building", "aeroway-area")
        line(style, water, "waterway")
        line(
            style, path, "highway_path", "railway", "railway_minor", "railway_transit",
            "aeroway-taxiway", "aeroway-runway", "boundary_state",
        )
        line(
            style, land, "road_pier", "railway_dashline", "railway_minor_dashline",
            "railway_transit_dashline",
        )
        line(style, street, "highway_minor")
        line(style, main, "highway_major_inner", "highway_major_subtle")
        line(style, motorway, "highway_motorway_inner", "highway_motorway_subtle")
        line(
            style, casing, "highway_major_casing", "highway_motorway_casing",
            "aeroway-runway-casing",
        )
        widenRoads(style)
        labels(style)
        if (!detailed) {
            DETAIL.forEach { style.getLayer(it)?.setProperties(visibility(Property.NONE)) }
        }
        if (buildings3d) addBuildings(style)
    }

    /** Clear steps between street, main road and motorway, so the route ahead stands out. */
    private fun widenRoads(style: Style) {
        val k = if (ink) 0.7f else 1f
        width(style, "highway_minor", 12f to 0.8f * k, 16f to 6f * k, 20f to 26f * k)
        width(style, "highway_major_inner", 11f to 1.8f * k, 16f to 11f * k, 20f to 36f * k)
        width(style, "highway_major_casing", 11f to 3f * k, 16f to 14.5f * k, 20f to 42f * k)
        width(style, "highway_motorway_inner", 6f to 1.4f * k, 16f to 15f * k, 20f to 44f * k)
        width(style, "highway_motorway_casing", 6f to 2.6f * k, 16f to 19.5f * k, 20f to 52f * k)
    }

    private fun width(style: Style, id: String, vararg stops: Pair<Float, Float>) {
        style.getLayer(id)?.setProperties(
            lineOpacity(1f),
            lineWidth(
                Expression.interpolate(
                    Expression.exponential(1.45f),
                    Expression.zoom(),
                    *stops.map { Expression.stop(it.first, it.second) }.toTypedArray(),
                ),
            ),
        )
    }

    private fun labels(style: Style) {
        LABELS.forEach { (id, size) ->
            val road = id.startsWith("highway")
            style.getLayer(id)?.setProperties(
                textColor(color(text)),
                textHaloColor(color(halo)),
                textHaloWidth(2f),
                textSize(size),
                textFont(arrayOf("Noto Sans Bold")),
            )
            if (!road && id != "water_name") {
                style.getLayer(id)?.setProperties(
                    textTransform(Property.TEXT_TRANSFORM_UPPERCASE),
                    textLetterSpacing(0.12f),
                )
            }
        }
        ARROWS.forEach { style.getLayer(it)?.setProperties(iconOpacity(0.35f)) }
    }

    private fun addBuildings(style: Style) {
        if (style.getSource("openmaptiles") == null) return
        val layer = FillExtrusionLayer("building-3d", "openmaptiles").apply {
            sourceLayer = "building"
            minZoom = 14.5f
            setProperties(
                fillExtrusionColor(color(building)),
                // Capped, so towers give depth without hiding the streets behind them.
                fillExtrusionHeight(
                    Expression.min(
                        Expression.coalesce(Expression.get("render_height"), Expression.literal(5f)),
                        Expression.literal(MAX_HEIGHT_M),
                    ),
                ),
                fillExtrusionBase(0f),
                fillExtrusionOpacity(0.8f),
            )
        }
        // Under every road layer: roads must stay readable in dense areas.
        val firstRoad = style.layers.firstOrNull { it.id.startsWith("highway") }?.id
        if (firstRoad != null) style.addLayerBelow(layer, firstRoad) else style.addLayer(layer)
    }

    /** A seamless tile of stained paper: slow blotches plus fine grain. */
    private fun paper(): Bitmap {
        val size = 256
        val base = color(land)
        val random = Random(7)
        val pixels = IntArray(size * size) { i ->
            val x = (i % size) * 2 * PI / size
            val y = (i / size) * 2 * PI / size
            val blotch = sin(x + 2 * sin(y)) + sin(2 * y + sin(x) * 1.5) + 0.6 * sin(3 * x - 2 * y)
            val shade = 1 + blotch * 0.014 + (random.nextDouble() - 0.5) * 0.055
            Color.rgb(
                (Color.red(base) * shade).toInt().coerceIn(0, 255),
                (Color.green(base) * shade).toInt().coerceIn(0, 255),
                (Color.blue(base) * shade).toInt().coerceIn(0, 255),
            )
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun color(hex: String) = Color.parseColor(hex)

    private fun fill(style: Style, hex: String, vararg ids: String) = ids.forEach {
        style.getLayer(it)?.setProperties(
            fillColor(color(hex)),
            fillOutlineColor(color(if (it == "building") casing else hex)),
        )
    }

    private fun line(style: Style, hex: String, vararg ids: String) =
        ids.forEach { style.getLayer(it)?.setProperties(lineColor(color(hex))) }

    private companion object {
        const val MAX_HEIGHT_M = 28f

        val LABELS = mapOf(
            "water_name" to 14f, "highway_name_other" to 14f, "highway_name_motorway" to 15f,
            "place_other" to 13f, "place_suburb" to 14f, "place_village" to 14f,
            "place_town" to 16f, "place_city" to 18f, "place_city_large" to 20f,
            "place_state" to 15f, "place_country_other" to 14f, "place_country_minor" to 14f,
            "place_country_major" to 16f,
        )
        val ARROWS = listOf("road_oneway", "road_oneway_opposite")
        val DETAIL = ARROWS + listOf(
            "highway_path", "railway_transit", "railway_transit_dashline", "railway_minor",
            "railway_minor_dashline", "road_area_pier", "road_pier",
        )
    }
}
