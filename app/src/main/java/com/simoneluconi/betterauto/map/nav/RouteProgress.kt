package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.turnDeg
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where the car is along a route: the point it has passed, how far along, and how far off the line. [againstM]: how
 * far the nearest part of the route going the other way from the car is (with a bearing given), else infinite.
 */
internal class RouteProgress(
    val index: Int,
    val alongM: Double,
    val offRouteM: Double,
    val cumulative: DoubleArray,
    val againstM: Double = Double.MAX_VALUE,
) {
    /** The point on the route's line where the car is, and the line's direction there (latitude, longitude, bearing). */
    fun pointOn(route: NavRoute): Triple<Double, Double, Float> {
        val i = index.coerceIn(0, route.size - 2)
        val length = cumulative[i + 1] - cumulative[i]
        val t = if (length <= 0) 0.0 else ((alongM - cumulative[i]) / length).coerceIn(0.0, 1.0)
        val lat = route.lat(i) + (route.lat(i + 1) - route.lat(i)) * t
        val lon = route.lon(i) + (route.lon(i + 1) - route.lon(i)) * t
        return Triple(lat, lon, bearingDeg(route.lat(i), route.lon(i), route.lat(i + 1), route.lon(i + 1)))
    }

    companion object {
        /**
         * Looks a little behind [fromIndex] and ahead of it, at most [maxAheadM] past [fromAlongM] (where the car
         * was last seen along the route): the car moves on along the route, not backwards, and not farther than it
         * can have driven. With the car's [bearing], a part of the route going the other way (the way back on the
         * other carriageway) is not taken.
         */
        fun locate(
            route: NavRoute,
            latitude: Double,
            longitude: Double,
            fromIndex: Int,
            maxAheadM: Double = Double.MAX_VALUE,
            bearing: Float? = null,
            fromAlongM: Double? = null,
        ): RouteProgress {
            val cumulative = cumulative(route)
            val cosLat = cos(Math.toRadians(latitude))
            var best = Double.MAX_VALUE
            var bestIndex = fromIndex
            var bestAlong = cumulative.getOrElse(fromIndex) { 0.0 }
            var against = Double.MAX_VALUE
            val startI = (fromIndex - 2).coerceAtLeast(0)
            // From the car, not from the start of its segment: along a straight road a segment is long, and counted
            // from its start the car drove out of reach of the next one ("off the route" on a straight road)
            val limit = (fromAlongM ?: cumulative.getOrElse(fromIndex) { 0.0 }) + maxAheadM
            for (i in startI until route.size - 1) {
                if (cumulative[i] > limit) break
                val ax = Math.toRadians(route.lon(i) - longitude) * cosLat * R
                val ay = Math.toRadians(route.lat(i) - latitude) * R
                val dx = Math.toRadians(route.lon(i + 1) - route.lon(i)) * cosLat * R
                val dy = Math.toRadians(route.lat(i + 1) - route.lat(i)) * R
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else ((-ax) * dx + (-ay) * dy).div(len2).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                val d = sqrt(px * px + py * py)
                if (bearing != null && len2 > MIN_HEADING_LEN_M * MIN_HEADING_LEN_M) {
                    val segment = bearingDeg(route.lat(i), route.lon(i), route.lat(i + 1), route.lon(i + 1))
                    if (abs(turnDeg(bearing, segment)) > OPPOSITE_DEG) {
                        against = min(against, d)
                        continue
                    }
                }
                if (d < best) {
                    best = d
                    bestIndex = i
                    bestAlong = cumulative[i] + t * sqrt(len2)
                }
                // Far ahead along the route already: the car is not there yet
                if (cumulative[i] - cumulative[startI] > LOOK_AHEAD_M && best < 30) break
            }
            return RouteProgress(bestIndex, bestAlong, best, cumulative, against)
        }

        /** How far along the route the car can have gone in [seconds] at [speedMs] (generous: fixes are late, speeds wrong). */
        fun aheadAllowance(speedMs: Double, seconds: Double): Double = max(speedMs, MIN_ALLOWANCE_MS) * seconds * 2 + AHEAD_MARGIN_M

        private fun cumulative(route: NavRoute): DoubleArray = route.cumulative

        private const val R = 6_371_000.0
        private const val LOOK_AHEAD_M = 2_000.0
        private const val MIN_ALLOWANCE_MS = 15.0
        private const val AHEAD_MARGIN_M = 150.0

        /** Further from the car's way than this, a part of the route goes the other way. */
        private const val OPPOSITE_DEG = 120.0

        /** Shorter segments have no direction to speak of. */
        private const val MIN_HEADING_LEN_M = 10.0
    }
}
