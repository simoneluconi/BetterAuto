package com.simoneluconi.betterauto.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavRoute
import kotlinx.coroutines.flow.map
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import com.simoneluconi.betterauto.ui.theme.SignWhite
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import kotlin.math.roundToInt

/**
 * Draws [route] (or nothing) and the [others] ways under it (a new trip's choice), adding their sources and lines the
 * first time: below the road names, so they stay readable. [wide]: the routes to choose from, seen whole from far out,
 * drawn thicker there (thin as while driving, they were hard to see on a region's map).
 */
internal fun showRoute(style: Style, route: NavRoute?, others: List<NavRoute> = emptyList(), wide: Boolean = false) {
    val source = style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE) ?: GeoJsonSource(ROUTE_SOURCE).also { s ->
        style.addSource(s)
        style.addSource(GeoJsonSource(ROUTE_OTHERS_SOURCE))
        fun line(id: String, source: String) = LineLayer(id, source).withProperties(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        )
        // Bottom to top: the other ways, then the route over them
        val layers = listOf(
            line(ROUTE_OTHERS_CASING, ROUTE_OTHERS_SOURCE), line(ROUTE_OTHERS_LINE, ROUTE_OTHERS_SOURCE),
            line(ROUTE_CASING, ROUTE_SOURCE), line(ROUTE_LINE, ROUTE_SOURCE),
        )
        for (layer in layers) if (style.getLayer(FIRST_LABEL) != null) style.addLayerBelow(layer, FIRST_LABEL) else style.addLayer(layer)
    }
    // Width at zoom 18 and far out (zoom 10 while driving; 6 and a little more by 12 for the choice)
    fun width(near: Float, far: Float) = if (wide) {
        Expression.interpolate(
            Expression.exponential(1.5f), Expression.zoom(),
            Expression.stop(6, far), Expression.stop(12, far * WIDE_AT_12), Expression.stop(18, near),
        )
    } else {
        Expression.interpolate(Expression.exponential(1.5f), Expression.zoom(), Expression.stop(10, far), Expression.stop(18, near))
    }
    val widths = if (wide) {
        listOf(ROUTE_OTHERS_CASING to width(26f, 12f), ROUTE_OTHERS_LINE to width(18f, 7f), ROUTE_CASING to width(30f, 15f), ROUTE_LINE to width(22f, 10f))
    } else {
        listOf(ROUTE_OTHERS_CASING to width(26f, 6f), ROUTE_OTHERS_LINE to width(18f, 3f), ROUTE_CASING to width(30f, 7f), ROUTE_LINE to width(22f, 4f))
    }
    for ((id, w) in widths) style.getLayer(id)?.setProperties(PropertyFactory.lineWidth(w))
    source.setGeoJson(route?.let { lineGeoJson(it.points) } ?: EMPTY_FEATURES)
    style.getSourceAs<GeoJsonSource>(ROUTE_OTHERS_SOURCE)?.setGeoJson(featureCollection(others.map { lineGeoJson(it.points) }))
}

/** The routes to choose from a little thicker at zoom 12 than far out, as a town comes closer. */
internal const val WIDE_AT_12 = 1.3f

internal fun colorRoute(style: Style, line: Color, others: Color, casing: Color) {
    style.getLayer(ROUTE_LINE)?.setProperties(PropertyFactory.lineColor(line.toArgb()))
    style.getLayer(ROUTE_CASING)?.setProperties(PropertyFactory.lineColor(casing.toArgb()))
    style.getLayer(ROUTE_OTHERS_LINE)?.setProperties(PropertyFactory.lineColor(others.toArgb()))
    style.getLayer(ROUTE_OTHERS_CASING)?.setProperties(PropertyFactory.lineColor(casing.toArgb()))
}

/**
 * The next maneuver as an arrow on the route: a white line along the road from a little before the turn to a little
 * after it (through a roundabout to its exit), with a head at the end, narrower than the route under it, and the same
 * for the one after when it follows close. Nothing for going straight on or the arrival. Added the first time, above the road names, which give way to it (one written
 * across it hid the head), and below the car.
 */
internal fun showManeuver(style: Style, route: NavRoute?, next: Maneuver?) {
    val line = style.getSourceAs<GeoJsonSource>(MANEUVER_SOURCE) ?: GeoJsonSource(MANEUVER_SOURCE).also { s ->
        style.addSource(s)
        style.addSource(GeoJsonSource(MANEUVER_HEAD_SOURCE))
        val width = Expression.interpolate(Expression.exponential(1.5f), Expression.zoom(), Expression.stop(12, 3f), Expression.stop(18, 18f))
        val iconSize = Expression.interpolate(Expression.exponential(1.5f), Expression.zoom(), Expression.stop(12, 0.35f), Expression.stop(18, 1.8f))
        val shaft = LineLayer(MANEUVER_LINE, MANEUVER_SOURCE).withProperties(
            PropertyFactory.lineCap(Property.LINE_CAP_BUTT), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineWidth(width), PropertyFactory.lineColor(SignWhite.toArgb()),
        )
        // Unseen marks all along the shaft: the names placed after them (every layer below) keep away from it
        val clear = SymbolLayer(MANEUVER_CLEAR_LAYER, MANEUVER_SOURCE).withProperties(
            PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
            PropertyFactory.symbolSpacing(CLEAR_SPACING_PX),
            PropertyFactory.iconImage(MANEUVER_HEAD),
            PropertyFactory.iconOpacity(0f),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconSize(iconSize),
        )
        val head = SymbolLayer(MANEUVER_HEAD_LAYER, MANEUVER_HEAD_SOURCE).withProperties(
            PropertyFactory.iconImage(MANEUVER_HEAD),
            PropertyFactory.iconRotate(Expression.get("bearing")),
            // Lying on the road, pointing along it, whatever else is drawn there
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconSize(iconSize),
        )
        // The location component's layers are the car: the arrow goes under it
        val car = style.layers.firstOrNull { it.id.startsWith(LOCATION_LAYERS) }?.id
        for (layer in listOf(shaft, clear, head)) {
            if (car != null) style.addLayerBelow(layer, car) else style.addLayer(layer)
        }
    }
    val heads = style.getSourceAs<GeoJsonSource>(MANEUVER_HEAD_SOURCE) ?: return
    // The one after too when it comes right after: the driver gets ready for both
    val pieces = if (route == null) emptyList() else {
        listOfNotNull(next, followingSoon(route, next)).map { arrowPiece(route, it) }.filter { it.size >= 4 }
    }
    line.setGeoJson(featureCollection(pieces.map { lineGeoJson(it) }))
    heads.setGeoJson(
        featureCollection(
            pieces.map { piece ->
                val n = piece.size / 2
                val bearing = bearingDeg(piece[2 * n - 4], piece[2 * n - 3], piece[2 * n - 2], piece[2 * n - 1])
                """{"type":"Feature","properties":{"bearing":$bearing},"geometry":{"type":"Point","coordinates":[${piece[2 * n - 1]},${piece[2 * n - 2]}]}}"""
            },
        ),
    )
}

/** The part of [route] [m]'s arrow covers (latitude, longitude pairs); none for going straight on or the arrival. */
internal fun arrowPiece(route: NavRoute, m: Maneuver): DoubleArray {
    if (m.kind == ManeuverKind.STRAIGHT || m.kind == ManeuverKind.ARRIVE) return DoubleArray(0)
    val at = route.cumulative[m.beginIndex]
    val end = m.exitIndex?.let { route.cumulative[it] } ?: at
    return route.slice(at - ARROW_BEFORE_M, end + ARROW_AFTER_M)
}

/** The maneuver after [next], when it comes within [FOLLOWING_M] of it (of a roundabout's exit). */
internal fun followingSoon(route: NavRoute, next: Maneuver?): Maneuver? {
    next ?: return null
    val after = route.maneuvers.getOrNull(route.maneuvers.indexOf(next) + 1) ?: return null
    val end = route.cumulative[next.exitIndex ?: next.beginIndex]
    return after.takeIf { route.cumulative[it.beginIndex] - end <= FOLLOWING_M }
}

internal fun featureCollection(features: List<String>) = """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""

/**
 * The head of the maneuver's arrow, pointing up: white, its two sides edged in [edge] so it shows past the route's
 * sides. The base stays open, flat and white: the shaft runs into it, one shape (edged all round, it looked shut off).
 */
internal fun arrowHeadBitmap(context: Context, edge: Color): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (metrics.density * ARROW_HEAD_DP).roundToInt().coerceAtLeast(8)
    // The car screen's density, as for the car's arrow: left at the phone's, MapLibre drew the head a third as big,
    // no wider than the line (a road test: "it doesn't look like an arrow")
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi }
    val canvas = android.graphics.Canvas(bitmap)
    // The two sides, from the base's left corner over the tip to its right one
    val sides = android.graphics.Path().apply {
        moveTo(size * 0.08f, size * 0.86f)
        lineTo(size / 2f, size * 0.08f)
        lineTo(size * 0.92f, size * 0.86f)
    }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = android.graphics.Paint.Join.ROUND }
    paint.style = android.graphics.Paint.Style.FILL
    paint.color = SignWhite.toArgb()
    canvas.drawPath(android.graphics.Path(sides).apply { close() }, paint)
    paint.style = android.graphics.Paint.Style.STROKE
    paint.strokeWidth = size * 0.06f
    paint.color = edge.toArgb()
    canvas.drawPath(sides, paint)
    return bitmap
}

/** A line through [points] (latitude, longitude pairs) as GeoJSON, which wants longitude first. */
internal fun lineGeoJson(points: DoubleArray): String = buildString {
    append("""{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[""")
    for (i in 0 until points.size / 2) {
        if (i > 0) append(',')
        append('[').append(points[2 * i + 1]).append(',').append(points[2 * i]).append(']')
    }
    append("]}}")
}

internal const val EMPTY_FEATURES = """{"type":"FeatureCollection","features":[]}"""
internal const val ROUTE_SOURCE = "betterauto-route"
internal const val ROUTE_LINE = "betterauto-route-line"
internal const val ROUTE_CASING = "betterauto-route-casing"
internal const val ROUTE_OTHERS_SOURCE = "betterauto-route-others"
internal const val ROUTE_OTHERS_LINE = "betterauto-route-others-line"
internal const val ROUTE_OTHERS_CASING = "betterauto-route-others-casing"

/** Room left around the routes in their overview, inside what the panels cover. */
internal val OVERVIEW_MARGIN = 48.dp
internal const val MANEUVER_SOURCE = "betterauto-maneuver"
internal const val MANEUVER_LINE = "betterauto-maneuver-line"
internal const val MANEUVER_HEAD_SOURCE = "betterauto-maneuver-head"
internal const val MANEUVER_HEAD_LAYER = "betterauto-maneuver-head"
internal const val MANEUVER_HEAD = "betterauto-maneuver-head-image"
internal const val MANEUVER_CLEAR_LAYER = "betterauto-maneuver-clear"
internal const val CLEAR_SPACING_PX = 12f

/** The start of the ids of the layers MapLibre's location component adds (LocationComponentConstants). */
internal const val LOCATION_LAYERS = "mapbox-location-"

/** The maneuver's arrow starts this far before the turn and ends this far after it (40 and 25 looked long). */
internal const val ARROW_BEFORE_M = 20.0
internal const val ARROW_AFTER_M = 20.0

/** The maneuver after the next one this close after it: an arrow for it too. */
internal const val FOLLOWING_M = 200.0
internal const val ARROW_HEAD_DP = 40f

/** The style's lowest label layer (res/raw/map_style.json): the route goes under it. */
internal const val FIRST_LABEL = "label_road"
