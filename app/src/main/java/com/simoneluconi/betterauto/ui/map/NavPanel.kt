package com.simoneluconi.betterauto.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.Units
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.ui.widgets.Clock12
import com.simoneluconi.betterauto.ui.widgets.Clock24
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.Lane
import com.simoneluconi.betterauto.map.nav.LaneTurn
import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavState
import com.simoneluconi.betterauto.map.nav.RoutePlanning
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.SignWhite
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * The next maneuver, as a factory navigation shows it: its arrow, how far it is, the street it leads onto, the lanes
 * to take as it comes near, and under it the arrival time with what is left, and the way to end the navigation ([onEnd]).
 * [compact]: smaller, for the home's map widget.
 */
@Composable
fun ManeuverCard(nav: NavState, modifier: Modifier = Modifier, onEnd: (() -> Unit)? = null, compact: Boolean = false) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val locale = LocalFormatLocale.current
    val next = nav.next
    val pad = if (compact) 12.dp else 16.dp
    Column(
        modifier
            .widthIn(max = if (compact) 360.dp else 460.dp)
            // As wide as its widest line, so the hairline spans the card
            .width(IntrinsicSize.Max)
            .shadow(8.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surface),
    ) {
        Row(
            Modifier.padding(pad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(pad),
        ) {
            Box(
                Modifier.size(if (compact) 60.dp else 76.dp).clip(RoundedCornerShape(if (compact) 16.dp else 18.dp)).background(colors.focus),
                contentAlignment = Alignment.Center,
            ) {
                val kind = next?.kind ?: ManeuverKind.ARRIVE
                // Clockwise where traffic keeps left: the arrow drawn for the right, mirrored. The U-turn is drawn
                // turning right (as where traffic keeps left): mirrored where it keeps right
                val keepLeft = roundaboutsClockwise()
                val mirrored = (kind == ManeuverKind.ROUNDABOUT && keepLeft) || (kind == ManeuverKind.U_TURN && !keepLeft)
                CarIcon(iconOf(kind), SignWhite, Modifier.size(if (compact) 40.dp else 52.dp).graphicsLayer { scaleX = if (mirrored) -1f else 1f })
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val distance = if (nav.rerouting) null else distanceText(nav.toNextM, units)
                CarLabel(distance ?: "…", if (compact) 28.sp else 34.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true)
                if (next != null) CarLabel(maneuverLabel(next), if (compact) 18.sp else 20.sp, colors.text2, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true)
            }
        }
        // The lanes to take, as the maneuver comes near (where the map data says which)
        if (next != null && next.lanes.isNotEmpty() && !nav.rerouting && nav.toNextM < LANES_SHOWN_M) {
            LaneStrip(next.lanes, Modifier.padding(start = pad, end = pad, bottom = if (compact) 10.dp else 14.dp))
        }
        Box(Modifier.padding(horizontal = pad).fillMaxWidth().height(1.dp).background(colors.line))
        Row(
            Modifier.padding(horizontal = if (compact) 14.dp else 18.dp, vertical = if (compact) 10.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp),
        ) {
            val arrival = LocalTime.now().plusSeconds(nav.remainingS.toLong())
            // The arrival time as the clocks of the launcher show time: 24 h or 12 h by the formats setting
            val clock = if (AppLocales.is24Hours(LocalContext.current, locale)) Clock24 else Clock12
            CarLabel(arrival.format(clock), if (compact) 18.sp else 20.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true)
            Box(Modifier.width(1.dp).height(18.dp).background(colors.line))
            CarLabel(distanceText(nav.remainingM, units), if (compact) 17.sp else 18.sp, colors.text2, weight = FontWeight.Bold, tabularNumbers = true)
            Box(Modifier.width(1.dp).height(18.dp).background(colors.line))
            CarLabel(durationText(nav.remainingS), if (compact) 17.sp else 18.sp, colors.text2, weight = FontWeight.Bold, tabularNumbers = true)
            onEnd?.let {
                Box(Modifier.weight(1f))
                EndButton(it)
            }
        }
        // The next stop on the way, with how far it is; the line above is for the whole trip
        nav.stop?.let { stop ->
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(colors.line))
            Row(
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CarIcon(CarIcons.Arrive, colors.text2, Modifier.size(20.dp))
                CarLabel(
                    stringResource(R.string.nav_card_stop, stop.name), 18.sp, colors.text, Modifier.weight(1f, fill = false),
                    weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true,
                )
                CarLabel(distanceText(nav.toStopM, units), 18.sp, colors.text2, weight = FontWeight.Bold, tabularNumbers = true)
            }
        }
    }
}

/**
 * The lanes before the next maneuver, left to right as on the road, with the lines between them: the ones to take in
 * the route's colour, the others faded, each with the arrow painted on it (the way the route goes, on those to take).
 */
@Composable
private fun LaneStrip(lanes: List<Lane>, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface2)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Many lanes (a motorway's toll plaza, a big junction) narrower, so they stay inside the card
        val many = lanes.size > MANY_LANES
        val box = if (many) 34.dp else 44.dp
        val arrow = if (many) 26.dp else 32.dp
        val keepLeft = roundaboutsClockwise()
        lanes.forEachIndexed { i, lane ->
            if (i > 0) Box(Modifier.width(2.dp).height(28.dp).background(colors.line))
            Box(Modifier.size(box), contentAlignment = Alignment.Center) {
                // A U-turn lane turns towards the middle of the road: the arrow (drawn turning right) mirrored where
                // traffic keeps right
                val flip = !keepLeft && lane.shown == LaneTurn.U_TURN
                CarIcon(
                    laneIcon(lane.shown), if (lane.use) colors.focus else colors.text2.copy(alpha = LANE_FADED),
                    Modifier.size(arrow).graphicsLayer { scaleX = if (flip) -1f else 1f },
                )
            }
        }
    }
}

/** A lane's painted arrow, drawn with the maneuvers' own. */
internal fun laneIcon(turn: LaneTurn): ImageVector = when (turn) {
    LaneTurn.STRAIGHT -> CarIcons.TurnStraight
    LaneTurn.SLIGHT_LEFT -> CarIcons.TurnSlightLeft
    LaneTurn.LEFT -> CarIcons.TurnLeft
    LaneTurn.SHARP_LEFT -> CarIcons.TurnSharpLeft
    LaneTurn.SLIGHT_RIGHT -> CarIcons.TurnSlightRight
    LaneTurn.RIGHT -> CarIcons.TurnRight
    LaneTurn.SHARP_RIGHT -> CarIcons.TurnSharpRight
    LaneTurn.U_TURN -> CarIcons.UTurn
}

/** The lanes show from this far before the maneuver: nearer, a lane change is still possible, and it matters. */
private const val LANES_SHOWN_M = 2_000.0

/** Lanes not to take, still seen as lanes. */
private const val LANE_FADED = 0.4f

/** More lanes than this are drawn narrower. */
private const val MANY_LANES = 6

/** Where traffic keeps left roundabouts turn clockwise: told by the steering wheel's side (the setting, else the car). */
@Composable
private fun roundaboutsClockwise(): Boolean {
    val settings = LauncherSettings.get(LocalContext.current)
    val side by settings.driverSide.collectAsStateWithLifecycle()
    val carSays by CarState.driverOnRight.collectAsStateWithLifecycle()
    return side.onRight(carSays)
}

/**
 * A trip without a route to follow, where the maneuver card goes: being calculated, or why none came, with a way
 * to ask again and to end it.
 */
@Composable
fun PlanningCard(planning: RoutePlanning, places: List<Destination>, onRetry: () -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val failed = planning != RoutePlanning.CALCULATING
    Column(
        modifier
            .widthIn(max = 460.dp)
            .shadow(8.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .background(colors.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (failed) Box(Modifier.size(12.dp).background(WarningAmber, CircleShape))
            CarLabel(planningText(planning, places).orEmpty(), 20.sp, colors.text, Modifier.weight(1f, fill = false), weight = FontWeight.Bold, maxLines = 3)
        }
        if (planning == RoutePlanning.NO_ROUTE) CarLabel(stringResource(R.string.nav_no_route_hint), 16.sp, colors.text2, maxLines = 2)
        if (failed) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val label = stringResource(R.string.nav_retry)
                Box(
                    Modifier
                        .height(40.dp)
                        .carClickable(RoundedCornerShape(50), label, onClick = onRetry)
                        .clip(RoundedCornerShape(50))
                        .background(colors.surface2)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CarLabel(label, 17.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
                }
                Box(Modifier.weight(1f))
                EndButton(onEnd)
            }
        }
    }
}

/**
 * The end of the navigation: a first tap or press asks, showing what it does, a second one ends it, so a trip with
 * its stops is not lost to a slip of the finger. The question goes away by itself after a while.
 */
@Composable
private fun EndButton(onEnd: () -> Unit) {
    val colors = LocalCarColors.current
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(asking) {
        if (asking) {
            delay(END_ASK_MS)
            asking = false
        }
    }
    val label = stringResource(R.string.nav_stop)
    Box(
        Modifier
            .height(40.dp)
            .widthIn(min = 40.dp)
            .carClickable(RoundedCornerShape(50), label) { if (asking) onEnd() else asking = true }
            .clip(RoundedCornerShape(50))
            .background(if (asking) colors.focus else colors.surface2)
            .padding(horizontal = if (asking) 16.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (asking) CarLabel(label, 17.sp, colors.bg, weight = FontWeight.Bold, maxLines = 1)
        else CarIcon(CarIcons.Close, colors.text, Modifier.size(20.dp))
    }
}

private const val END_ASK_MS = 4_000L

/**
 * What the card says under the distance, read at a glance: the street it leads onto, else a few words for the
 * maneuver, never the server's whole sentence ("Svolta a destra su… Poi…"). A roundabout says its exit first.
 */
@Composable
private fun maneuverLabel(m: Maneuver): String {
    val exit = m.roundaboutExit?.takeIf { m.kind == ManeuverKind.ROUNDABOUT }?.let { stringResource(R.string.nav_card_exit, it) }
    val street = m.street?.substringBefore('/')?.trim()?.takeIf { it.isNotEmpty() }
    if (exit != null) return if (street != null) "$exit · $street" else exit
    return street ?: stringResource(
        when (m.kind) {
            ManeuverKind.STRAIGHT -> R.string.nav_card_straight
            ManeuverKind.SLIGHT_RIGHT -> R.string.nav_card_slight_right
            ManeuverKind.RIGHT -> R.string.nav_card_right
            ManeuverKind.SHARP_RIGHT -> R.string.nav_card_sharp_right
            ManeuverKind.SLIGHT_LEFT -> R.string.nav_card_slight_left
            ManeuverKind.LEFT -> R.string.nav_card_left
            ManeuverKind.SHARP_LEFT -> R.string.nav_card_sharp_left
            ManeuverKind.U_TURN -> R.string.nav_card_u_turn
            ManeuverKind.ROUNDABOUT -> R.string.nav_card_roundabout
            ManeuverKind.ARRIVE -> R.string.nav_destination_label
        },
    )
}

/** A maneuver's arrow: on the card, and drawn for the car's cluster. */
internal fun iconOf(kind: ManeuverKind): ImageVector = when (kind) {
    ManeuverKind.STRAIGHT -> CarIcons.TurnStraight
    ManeuverKind.SLIGHT_RIGHT -> CarIcons.TurnSlightRight
    ManeuverKind.RIGHT -> CarIcons.TurnRight
    ManeuverKind.SHARP_RIGHT -> CarIcons.TurnSharpRight
    ManeuverKind.SLIGHT_LEFT -> CarIcons.TurnSlightLeft
    ManeuverKind.LEFT -> CarIcons.TurnLeft
    ManeuverKind.SHARP_LEFT -> CarIcons.TurnSharpLeft
    ManeuverKind.U_TURN -> CarIcons.UTurn
    ManeuverKind.ROUNDABOUT -> CarIcons.Roundabout
    ManeuverKind.ARRIVE -> CarIcons.Arrive
}

/** "350 m", "1,2 km": rounded as a driver reads it, in the driver's units. */
@Composable
internal fun distanceText(metres: Double, units: Units): String {
    if (units.imperial) {
        val miles = metres / 1609.344
        return if (miles < 0.1) stringResource(R.string.nav_distance_ft, (metres * 3.28084 / 50).roundToInt() * 50)
        else units.distance(metres / 1000, decimals = if (miles < 10) 1 else 0)
    }
    if (metres < 1000) {
        val step = if (metres < 300) 10 else 50
        return stringResource(R.string.nav_distance_m, (metres / step).roundToInt() * step)
    }
    return units.distance(metres / 1000, decimals = if (metres < 10_000) 1 else 0)
}

/** "8 min", "1 h 20". */
@Composable
internal fun durationText(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
    return if (minutes < 60) stringResource(R.string.nav_duration_min, minutes)
    else stringResource(R.string.nav_duration_hours, minutes / 60, minutes % 60)
}
