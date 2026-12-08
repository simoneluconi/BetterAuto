package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.distanceM
import org.json.JSONArray
import org.json.JSONObject

/** What a maneuver looks like on its sign: the arrow shown in the next-turn card. */
enum class ManeuverKind { STRAIGHT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, U_TURN, ROUNDABOUT, ARRIVE }

/** Where a lane goes, as the arrow painted on it shows. */
enum class LaneTurn { STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, U_TURN }

/**
 * One lane before a maneuver (the lanes go left to right): the ways it goes ([turns]), whether it is one to take
 * ([use]), and the way its arrow is drawn ([shown]: the one the route takes from it, when it is used).
 */
data class Lane(val turns: List<LaneTurn>, val use: Boolean, val shown: LaneTurn)

/** One step of the route: where it starts along the shape and what to say about it. */
data class Maneuver(
    val kind: ManeuverKind,
    /** Shown on the card ("Svolta a destra su Via Roma."). */
    val instruction: String,
    /** The street it leads onto, when it has one. */
    val street: String?,
    /** Spoken just before it. */
    val spokenNow: String,
    /** Spoken a while before it, without the distance ("Svolta a destra su Via Roma"). */
    val spokenSoon: String,
    /** Index into the route's points where it happens. */
    val beginIndex: Int,
    /** Roundabout exit to take, when it is one. */
    val roundaboutExit: Int? = null,
    /** The arrival at a stop on the way: which one (0 the first); null for every other maneuver and the destination. */
    val stop: Int? = null,
    /** Where a roundabout is left (index into the route's points), for the arrow drawn on the map. */
    val exitIndex: Int? = null,
    /** The lanes before it, left to right, when the map data says which to take (most junctions say nothing). */
    val lanes: List<Lane> = emptyList(),
)

/**
 * A route to follow: its line (latitude, longitude pairs), the maneuvers along it, length and time. With stops it
 * is one leg per stop and one to the destination, joined: [legEnds] holds the last point of each.
 */
class NavRoute(
    val points: DoubleArray,
    val maneuvers: List<Maneuver>,
    val lengthM: Double,
    val durationS: Double,
    val legEnds: IntArray = intArrayOf(points.size / 2 - 1),
    /** Valhalla's seconds from the start to each point (each maneuver's time over its stretch); null without them. */
    private val secondsToPoint: DoubleArray? = null,
    /** Some of it is a toll road: said when the routes are shown to choose from. */
    val hasToll: Boolean = false,
) {
    val size: Int get() = points.size / 2
    fun lat(i: Int) = points[2 * i]
    fun lon(i: Int) = points[2 * i + 1]

    /** How far along the route each point is, in metres (the first at 0). */
    val cumulative: DoubleArray by lazy {
        val out = DoubleArray(size)
        for (i in 1 until size) out[i] = out[i - 1] + distanceM(lat(i - 1), lon(i - 1), lat(i), lon(i))
        out
    }

    /** The same route with other words for its maneuvers. */
    fun withManeuvers(maneuvers: List<Maneuver>) = NavRoute(points, maneuvers, lengthM, durationS, legEnds, secondsToPoint, hasToll)

    /**
     * Valhalla's time from the start to [alongM] metres along: a town stretch weighs more than as many metres of
     * main road. Without the maneuvers' times, the route's time shared out by distance.
     */
    fun secondsTo(alongM: Double): Double {
        val c = cumulative
        val total = c.last()
        if (total <= 0) return 0.0
        val m = alongM.coerceIn(0.0, total)
        val times = secondsToPoint ?: return durationS * m / total
        var i = java.util.Arrays.binarySearch(c, m)
        if (i < 0) i = -i - 2
        i = i.coerceIn(0, size - 2)
        val length = c[i + 1] - c[i]
        val t = if (length <= 0) 0.0 else (m - c[i]) / length
        return times[i] + (times[i + 1] - times[i]) * t
    }

    /** The point [alongM] metres along the route (kept on it) and the line's direction there: latitude, longitude, bearing. */
    fun pointAt(alongM: Double): Triple<Double, Double, Float> {
        val c = cumulative
        val m = alongM.coerceIn(0.0, c.last())
        var i = java.util.Arrays.binarySearch(c, m)
        if (i < 0) i = -i - 2
        i = i.coerceIn(0, size - 2)
        // Points on top of each other have no direction: the next piece that has one
        var j = i
        while (j < size - 2 && c[j + 1] - c[j] <= 0) j++
        val length = c[i + 1] - c[i]
        val t = if (length <= 0) 0.0 else ((m - c[i]) / length).coerceIn(0.0, 1.0)
        return Triple(
            lat(i) + (lat(i + 1) - lat(i)) * t,
            lon(i) + (lon(i + 1) - lon(i)) * t,
            bearingDeg(lat(j), lon(j), lat(j + 1), lon(j + 1)),
        )
    }

    /**
     * The piece of the route's line from [fromM] to [toM] along it (latitude, longitude pairs), cut where those
     * distances fall between points; empty when it has no length.
     */
    fun slice(fromM: Double, toM: Double): DoubleArray {
        val c = cumulative
        val from = fromM.coerceIn(0.0, c.last())
        val to = toM.coerceIn(0.0, c.last())
        if (to <= from) return DoubleArray(0)
        val out = ArrayList<Double>()
        fun at(m: Double) {
            val i = (c.indexOfLast { it <= m }).coerceIn(0, size - 2)
            val length = c[i + 1] - c[i]
            val t = if (length <= 0) 0.0 else ((m - c[i]) / length).coerceIn(0.0, 1.0)
            out += lat(i) + (lat(i + 1) - lat(i)) * t
            out += lon(i) + (lon(i + 1) - lon(i)) * t
        }
        at(from)
        for (i in 0 until size) if (c[i] > from && c[i] < to) {
            out += lat(i)
            out += lon(i)
        }
        at(to)
        return out.toDoubleArray()
    }

    companion object {
        /**
         * A route from Valhalla's `/route` answer (https://valhalla.github.io/valhalla/api/turn-by-turn/api-reference/):
         * every leg's shape (polyline, 6 decimals) and maneuvers, joined, already in the language asked for.
         */
        fun fromValhalla(json: String): NavRoute = fromTrip(JSONObject(json).getJSONObject("trip"))

        /** The best route first, then the other ways Valhalla offers (asked with `alternates`; none with stops). */
        fun allFromValhalla(json: String): List<NavRoute> {
            val answer = JSONObject(json)
            val alternates = answer.optJSONArray("alternates")
            val others = (0 until (alternates?.length() ?: 0)).mapNotNull { i ->
                alternates?.optJSONObject(i)?.optJSONObject("trip")?.let { runCatching { fromTrip(it) }.getOrNull() }
            }
            return listOf(fromTrip(answer.getJSONObject("trip"))) + others
        }

        private fun fromTrip(trip: JSONObject): NavRoute {
            val legs = trip.getJSONArray("legs")
            val points = ArrayList<Double>()
            val maneuvers = ArrayList<Maneuver>()
            val legEnds = IntArray(legs.length())
            // Every maneuver's stretch (first and last point) and Valhalla's time for it, in order
            val stretches = ArrayList<Triple<Int, Int, Double>>()
            var timed = true
            for (l in 0 until legs.length()) {
                val leg = legs.getJSONObject(l)
                // The legs' maneuvers count their points from the start of the leg
                val offset = points.size / 2
                decodePolyline6(leg.getString("shape")).forEach { points += it }
                legEnds[l] = points.size / 2 - 1
                val list = leg.getJSONArray("maneuvers")
                for (i in 0 until list.length()) {
                    val m = list.getJSONObject(i)
                    if (m.has("time") && m.has("end_shape_index")) {
                        stretches += Triple(offset + m.optInt("begin_shape_index"), offset + m.optInt("end_shape_index"), m.optDouble("time"))
                    } else {
                        timed = false
                    }
                    // The way out of a roundabout is already in its entry ("take the 2nd exit"): shown twice, the
                    // card and the cluster would show a second roundabout right after the first
                    if (m.optInt("type") == ROUNDABOUT_EXIT) {
                        // Where the arrow over the roundabout ends
                        val last = maneuvers.lastOrNull()
                        if (last?.kind == ManeuverKind.ROUNDABOUT) maneuvers[maneuvers.size - 1] = last.copy(exitIndex = offset + m.optInt("begin_shape_index"))
                        continue
                    }
                    val instruction = m.optString("instruction")
                    val kind = kindOf(m.optInt("type"))
                    maneuvers += Maneuver(
                        kind = kind,
                        instruction = instruction,
                        street = m.optJSONArray("street_names")?.optString(0)?.takeIf { it.isNotBlank() },
                        spokenNow = m.optString("verbal_pre_transition_instruction").ifBlank { instruction },
                        spokenSoon = m.optString("verbal_succinct_transition_instruction").ifBlank { m.optString("verbal_transition_alert_instruction") }
                            .ifBlank { instruction },
                        beginIndex = offset + m.optInt("begin_shape_index"),
                        roundaboutExit = m.optInt("roundabout_exit_count").takeIf { it > 0 },
                        stop = l.takeIf { kind == ManeuverKind.ARRIVE && l < legs.length() - 1 },
                        lanes = lanesOf(m.optJSONArray("lanes")),
                    )
                }
            }
            val summary = trip.getJSONObject("summary")
            val toll = summary.optBoolean("has_toll")
            val route = NavRoute(points.toDoubleArray(), maneuvers, summary.optDouble("length") * 1000, summary.optDouble("time"), legEnds, hasToll = toll)
            if (!timed || stretches.isEmpty()) return route
            return NavRoute(route.points, maneuvers, route.lengthM, route.durationS, legEnds, secondsToPoints(route.cumulative, stretches), toll)
        }

        /** Each stretch's time spread over its points by distance, added up from the start. */
        internal fun secondsToPoints(cumulative: DoubleArray, stretches: List<Triple<Int, Int, Double>>): DoubleArray {
            val out = DoubleArray(cumulative.size)
            var before = 0.0
            for ((from, to, seconds) in stretches) {
                val s = from.coerceIn(0, cumulative.size - 1)
                val e = to.coerceIn(s, cumulative.size - 1)
                val span = cumulative[e] - cumulative[s]
                out[s] = before
                for (i in s + 1..e) out[i] = before + if (span > 0) seconds * (cumulative[i] - cumulative[s]) / span else seconds
                before += seconds
            }
            // Points past the last stretch (none in Valhalla's answers) at the end
            for (i in 1 until out.size) if (out[i] < out[i - 1]) out[i] = out[i - 1]
            return out
        }

        /** Valhalla's maneuver types, by the arrow a driver expects. */
        internal fun kindOf(type: Int): ManeuverKind = when (type) {
            9, 18, 20, 23, 37 -> ManeuverKind.SLIGHT_RIGHT
            10 -> ManeuverKind.RIGHT
            11 -> ManeuverKind.SHARP_RIGHT
            16, 19, 21, 24, 38 -> ManeuverKind.SLIGHT_LEFT
            15 -> ManeuverKind.LEFT
            14 -> ManeuverKind.SHARP_LEFT
            12, 13 -> ManeuverKind.U_TURN
            26, 27 -> ManeuverKind.ROUNDABOUT
            4, 5, 6 -> ManeuverKind.ARRIVE
            else -> ManeuverKind.STRAIGHT
        }

        /** Valhalla's "exit the roundabout" maneuver. */
        private const val ROUNDABOUT_EXIT = 27

        /**
         * A maneuver's lanes (asked with `turn_lanes`): each one's `directions`, and `active` (the one to take) or
         * `valid` (one that also does), as bits of Valhalla's turn lanes (baldr/turnlanes.h). None when no lane is
         * marked to take: lanes alone, without which to take, would only puzzle the driver.
         */
        internal fun lanesOf(list: JSONArray?): List<Lane> {
            list ?: return emptyList()
            val lanes = (0 until list.length()).mapNotNull { i ->
                val lane = list.optJSONObject(i) ?: return@mapNotNull null
                val turns = turnsOf(lane.optInt("directions"))
                val taken = turnsOf(lane.optInt("active")).ifEmpty { turnsOf(lane.optInt("valid")) }
                Lane(turns, use = taken.isNotEmpty(), shown = taken.firstOrNull() ?: turns.firstOrNull() ?: LaneTurn.STRAIGHT)
            }
            return lanes.takeIf { all -> all.any { it.use } }.orEmpty()
        }

        /** The ways in Valhalla's turn lane bits; "none" (no marking) counts as straight on. */
        private fun turnsOf(bits: Int): List<LaneTurn> = buildList {
            if (bits and (LANE_NONE or LANE_THROUGH) != 0) add(LaneTurn.STRAIGHT)
            if (bits and LANE_SLIGHT_LEFT != 0 || bits and LANE_MERGE_LEFT != 0) add(LaneTurn.SLIGHT_LEFT)
            if (bits and LANE_LEFT != 0) add(LaneTurn.LEFT)
            if (bits and LANE_SHARP_LEFT != 0) add(LaneTurn.SHARP_LEFT)
            if (bits and LANE_SLIGHT_RIGHT != 0 || bits and LANE_MERGE_RIGHT != 0) add(LaneTurn.SLIGHT_RIGHT)
            if (bits and LANE_RIGHT != 0) add(LaneTurn.RIGHT)
            if (bits and LANE_SHARP_RIGHT != 0) add(LaneTurn.SHARP_RIGHT)
            if (bits and LANE_REVERSE != 0) add(LaneTurn.U_TURN)
        }.distinct()

        private const val LANE_NONE = 1
        private const val LANE_THROUGH = 1 shl 1
        private const val LANE_SHARP_LEFT = 1 shl 2
        private const val LANE_LEFT = 1 shl 3
        private const val LANE_SLIGHT_LEFT = 1 shl 4
        private const val LANE_SLIGHT_RIGHT = 1 shl 5
        private const val LANE_RIGHT = 1 shl 6
        private const val LANE_SHARP_RIGHT = 1 shl 7
        private const val LANE_REVERSE = 1 shl 8
        private const val LANE_MERGE_LEFT = 1 shl 9
        private const val LANE_MERGE_RIGHT = 1 shl 10

        /** An encoded polyline with 6 decimals (Valhalla's) into latitude, longitude pairs. */
        internal fun decodePolyline6(encoded: String): DoubleArray {
            val out = ArrayList<Double>()
            var i = 0
            var lat = 0L
            var lon = 0L
            while (i < encoded.length) {
                for (axis in 0..1) {
                    var result = 0L
                    var shift = 0
                    while (true) {
                        val b = encoded[i++].code - 63
                        result = result or ((b and 0x1F).toLong() shl shift)
                        shift += 5
                        if (b < 0x20) break
                    }
                    val delta = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                    if (axis == 0) lat += delta else lon += delta
                }
                out += lat / 1e6
                out += lon / 1e6
            }
            return out.toDoubleArray()
        }
    }
}
