package com.simoneluconi.betterauto.map.nav

import android.content.Context
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.MapFix
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.car.VehicleField
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.GuidanceVoice
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.min

/** Where the guidance stands: the route, the next maneuver and how far it is, what is left, the next stop. */
data class NavState(
    val route: NavRoute,
    val next: Maneuver?,
    val toNextM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val arrived: Boolean = false,
    val rerouting: Boolean = false,
    /** The next stop on the way (null with none left), and how far along the route it is. */
    val stop: Destination? = null,
    val toStopM: Double = 0.0,
)

/**
 * A new trip's routes before the guidance starts: the best first, then the other ways; [chosen] is the one that will
 * be followed, from [startsAt] ([SystemClock.elapsedRealtime]) unless the driver presses Go or drives off before;
 * null once the driver touched the choice: then only Go or driving off start it.
 * [updating]: being asked again (the route's preferences changed on it, the trip changed): these stay on screen meanwhile.
 */
data class RoutePreview(val routes: List<NavRoute>, val chosen: Int, val startsAt: Long?, val updating: Boolean = false)

/** Why there is a trip but no route to follow: being calculated, none exists, or the server can't be reached. */
enum class RoutePlanning { CALCULATING, NO_ROUTE, OFFLINE }

/**
 * Turn-by-turn guidance along the [Trip], while a car screen is up: a route from Valhalla through the stops to
 * the destination, followed with [MapLocation]'s position, the next maneuver and the distance to it, a new route
 * when the car leaves this one or the trip changes (a stop added, moved, reached), the instructions spoken as a
 * navigation app does (the car's guidance stream, or the phone with the music lowered). While a route is on, the
 * position is followed even with no map on screen; with no trip or no car screen nothing runs.
 *
 * Everything on the main thread (the work per position is small; the network has its own threads), so the
 * state, the voice and the trip are never changed from two threads at once.
 *
 * The route comes from the public demonstration server of Valhalla (OpenStreetMap data): for trying it on the
 * bench only, the source for everyday use is still to be chosen.
 */
object Navigation {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow<NavState?>(null)
    val state: StateFlow<NavState?> = _state

    private val _planning = MutableStateFlow<RoutePlanning?>(null)

    /** Set while a trip waits for its route (null once one is followed, or with no trip). */
    val planning: StateFlow<RoutePlanning?> = _planning

    private val _preview = MutableStateFlow<RoutePreview?>(null)

    /** A new trip's routes, shown to choose from before the guidance starts; null otherwise. */
    val preview: StateFlow<RoutePreview?> = _preview

    /**
     * Go was pressed on the preview: a state, not an event, so a press while the routes are asked again (or before the
     * wait has started listening) is not lost. Cleared for every new trip.
     */
    private val previewGo = MutableStateFlow(false)

    private val retrySignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private var screens = 0
    private var watch: Job? = null
    private var job: Job? = null
    private var goneJob: Job? = null
    private var arrivalJob: Job? = null

    /** This run of the guidance reached the destination (for the pace kept as it ends). */
    private var arrivedThisTrip = false
    private var releaseLocation: (() -> Unit)? = null
    private var voice: NavVoice? = null
    private var appContext: Context? = null

    // Following the route
    private var lastIndex = 0
    private var lastAlong = 0.0
    private var lastFixAt = 0L
    private var offRouteFixes = 0
    private var nextRerouteAt = 0L
    private var rerouteGap = REROUTE_EVERY_MS
    private var onRouteSince = 0L
    private var standingNearSince = 0L

    /** How this driver keeps to Valhalla's times: the arrival time comes from it. */
    private val pace = TripPace()

    // The maneuvers already announced, by where they are: a new route (the trip changed, a reroute) brings the same
    // turn again under another index, and the driver heard it already
    private var spokenSoon: SpokenManeuver? = null
    private var spokenNow: SpokenManeuver? = null

    /**
     * A car screen came up: the trip there is, or one set later, is guided while a screen is up. A trip broken off
     * (the car switched off on the way) goes on, without the places reached during the break. Back within a few
     * seconds (the screen rebuilt, the link dropped for a moment) the guidance simply goes on. Main thread.
     */
    fun screenShown(context: Context) {
        Trip.init(context)
        appContext = context.applicationContext
        if (screens++ > 0) return
        goneJob?.let {
            it.cancel()
            goneJob = null
            EventLog.log("Navigation: the car screen is back, guidance goes on")
            return
        }
        Trip.expireOld()
        var first = true
        watch = scope.launch {
            Trip.places.collect { places ->
                when {
                    places.isEmpty() -> pause()
                    job == null -> follow(resumed = first && Trip.interrupted)
                }
                first = false
            }
        }
    }

    /**
     * The car screen went away: after a few seconds without it the guidance stops, the trip stays for the next
     * connection. Meanwhile nothing is said. Main thread.
     */
    fun screenGone() {
        if (screens == 0) return
        if (--screens > 0) return
        voice?.silence()
        goneJob = scope.launch {
            delay(GONE_GRACE_MS)
            goneJob = null
            watch?.cancel()
            watch = null
            if (job != null) MapLocation.fix.value.let { Trip.interrupt(it?.latitude, it?.longitude) }
            // A choice nobody will see: not asked again at the next connection
            Trip.clearOffer()
            pause()
        }
    }

    /** The driver ends the trip. */
    fun end() {
        EventLog.log("Navigation: ended")
        Trip.clear()
    }

    /** The driver asks for the route again, after none could be found or the server could not be reached. */
    fun retry() {
        if (job != null) retrySignal.tryEmit(Unit)
    }

    private fun follow(resumed: Boolean) {
        val context = appContext ?: return
        // Guidance needs the position even with no map on screen
        releaseLocation = MapLocation.request(context)
        voice = NavVoice(context)
        // Nothing carried over from the last trip
        lastFixAt = 0L
        nextRerouteAt = 0L
        rerouteGap = REROUTE_EVERY_MS
        onRouteSince = 0L
        spokenSoon = null
        spokenNow = null
        val usual = PaceHistory.usualRatio(PaceHistory.all(context))
        pace.reset(usual)
        if (usual != null) EventLog.log("Navigation: the arrival time starts from the usual pace, x%.2f".format(java.util.Locale.ROOT, usual))
        arrivedThisTrip = false
        _planning.value = RoutePlanning.CALCULATING
        EventLog.log(if (resumed) "Navigation: trip resumed" else "Navigation: started")
        job = scope.launch {
            // Muted while speaking: quiet at once
            launch { LauncherSettings.get(context).guidanceVoice.collect { if (it == GuidanceVoice.MUTE) voice?.silence() } }
            val start = waitForFix()
            // After a short break the driver already heard the first instruction
            var quiet = false
            if (resumed) {
                quiet = Trip.breakMs() < Trip.MIN_BREAK_MS
                val dropped = Trip.resume(start.latitude, start.longitude)
                if (dropped > 0) EventLog.log("Navigation: $dropped place(s) reached during the break")
            }
            var firstTrip = true
            // The trip being guided (Trip.tripNumber when it was set): a new one is shown first to choose its route
            // from. A trip resumed is already on its way
            var guided = if (resumed) Trip.tripNumber.value else NOT_GUIDED
            var routed: List<Destination>? = null
            // A new route whenever the trip or the route's preferences change; until then, the way along this one
            combine(Trip.places, LauncherSettings.get(context).routePreferencesFlow) { places, _ -> places }.collectLatest { places ->
                if (places.isEmpty()) return@collectLatest
                // A trip being edited (a stop dragged place by place) is routed once, when it settles; a preference
                // (switched on the routes to choose from) at once, after a moment for the next one
                if (!firstTrip) delay(if (places == routed) PREFERENCES_SETTLE_MS else TRIP_SETTLE_MS)
                firstTrip = false
                routed = places
                val trip = Trip.tripNumber.value
                routeUntilFound(places, speakFirst = !quiet, preview = trip != guided)
                guided = trip
                quiet = false
                MapLocation.fix.filterNotNull().conflate().collect { onFix(it, places) }
            }
        }
    }

    private fun pause() {
        arrivalJob?.cancel()
        arrivalJob = null
        _planning.value = null
        _preview.value = null
        previewGo.value = false
        if (job == null && _state.value == null) return
        if (job != null) keepPace()
        job?.cancel()
        job = null
        releaseLocation?.invoke()
        releaseLocation = null
        voice?.shutdown()
        voice = null
        _state.value = null
        EventLog.log("Navigation: guidance off")
    }

    /** A position from now, not the one kept from the last time a map was open (maybe hours ago, elsewhere). */
    private suspend fun waitForFix(): MapFix =
        MapLocation.fix.filterNotNull().first { SystemClock.elapsedRealtime() - it.at < FRESH_FIX_MS }

    /**
     * Routes until a route is found: with no route at all, waits for the driver to ask again ([retry]); with the
     * server out of reach, tries again later and later (or at once when asked). [preview]: a new trip, its routes
     * shown first to choose from ([previewAndBegin]).
     */
    private suspend fun routeUntilFound(places: List<Destination>, speakFirst: Boolean, preview: Boolean = false) {
        var wait = RETRY_MS
        while (true) {
            val from = waitForFix()
            when (if (preview) previewAndBegin(from, places, speakFirst) else route(from, places, speakFirst)) {
                RouteResult.FOUND -> return
                RouteResult.NO_ROUTE -> {
                    // Nothing to follow: the old route would lead to the old trip
                    _state.value = null
                    _planning.value = RoutePlanning.NO_ROUTE
                    retrySignal.first()
                }
                RouteResult.FAILED -> {
                    _state.value = _state.value?.copy(rerouting = true)
                    _planning.value = RoutePlanning.OFFLINE
                    withTimeoutOrNull(wait) { retrySignal.first() }
                    wait = min(wait * 2, MAX_RETRY_MS)
                }
            }
            _planning.value = RoutePlanning.CALCULATING
        }
    }

    private enum class RouteResult { FOUND, NO_ROUTE, FAILED }

    /** A new route from [from] through [places]; why not when none could be had (logged). */
    private suspend fun route(from: MapFix, places: List<Destination>, speakFirst: Boolean = true): RouteResult {
        val got = fetch(from, places, alternates = 0)
        if (got.result == RouteResult.FOUND) begin(got.routes.first(), places, speakFirst)
        return got.result
    }

    /**
     * A new trip: its routes (the best and, with no stops, up to [ALTERNATES] other ways) shown on the map to choose
     * from ([preview]), then the one chosen followed: on Go ([startNow]), as the car moves off, or after [PREVIEW_MS]
     * if the driver leaves it alone (touched, [holdPreview], it waits for Go). A change of the trip meanwhile cancels
     * it (a new preview comes).
     */
    private suspend fun previewAndBegin(from: MapFix, places: List<Destination>, speakFirst: Boolean): RouteResult {
        val again = _preview.value != null
        // Asked again after the driver touched the choice (an avoid chip): the new routes wait for Go too
        val held = again && _preview.value?.startsAt == null
        if (again) {
            // Asked again (a preference switched on it): the routes there were stay meanwhile, and Go pressed stays
            _preview.value = _preview.value?.copy(updating = true)
        } else {
            previewGo.value = false
            // A trip replacing the one being guided: its turn arrow, card and cluster are over
            _state.value = null
        }
        val got = fetch(from, places, alternates = if (places.size == 1) ALTERNATES else 0)
        if (got.result != RouteResult.FOUND) {
            _preview.value = null
            return got.result
        }
        _planning.value = null
        val routes = got.routes
        // Already on its way (a passenger set the trip on the phone while driving), or Go already pressed: no choice
        // to show, the best route at once
        val now = MapLocation.fix.value
        val moving = now != null && movedOff(now, from) || (from.speedMs ?: 0f) > MOVING_OFF_MS
        if (moving || previewGo.value) {
            EventLog.log("Navigation: route 1 of ${routes.size} taken (${if (moving) "already moving" else "go"})")
            begin(routes.first(), places, speakFirst)
            _preview.value = null
            previewGo.value = false
            return RouteResult.FOUND
        }
        _preview.value = RoutePreview(routes, 0, if (held) null else SystemClock.elapsedRealtime() + PREVIEW_MS)
        EventLog.log("Navigation: ${routes.size} route(s) to choose from")
        val chosen = try {
            var why: String? = null
            while (why == null) {
                // Held: no start by time, only Go or driving off
                val startsAt = _preview.value?.let { it.startsAt ?: Long.MAX_VALUE } ?: 0L
                val wait = startsAt - SystemClock.elapsedRealtime()
                why = if (wait <= 0) "time" else withTimeoutOrNull(wait) {
                    merge(
                        previewGo.filter { it }.map { "go" },
                        MapLocation.fix.filterNotNull().filter { movedOff(it, from) }.map { "moving" },
                    ).first()
                }
                // A timeout with no start any more (the driver touched the choice meanwhile) goes on waiting
            }
            val index = _preview.value?.chosen ?: 0
            EventLog.log("Navigation: route ${index + 1} of ${routes.size} taken ($why)")
            routes[index.coerceIn(routes.indices)]
        } catch (e: CancellationException) {
            // The trip or a preference changed: new routes come, these stay until then (no trip: pause clears them)
            _preview.value = _preview.value?.copy(updating = true)
            throw e
        }
        // The route on the map before the choice goes, so the map never draws a frame with neither
        begin(chosen, places, speakFirst)
        _preview.value = null
        previewGo.value = false
        return RouteResult.FOUND
    }

    /** The car is on its way: driving, or already well away from where the routes were asked. */
    private fun movedOff(fix: MapFix, from: MapFix) =
        (fix.speedMs ?: 0f) > MOVING_OFF_MS || distanceM(fix.latitude, fix.longitude, from.latitude, from.longitude) > MOVED_OFF_M

    /** The driver picks another route of the preview: it waits for Go now ([holdPreview]). Main thread. */
    fun choosePreview(index: Int) {
        val current = _preview.value ?: return
        if (index == current.chosen || index !in current.routes.indices) return
        holdPreview()
        _preview.value = _preview.value?.copy(chosen = index)
    }

    /**
     * The driver touched the preview (a tap anywhere on the map, the knob on it): no start by time any more, the
     * guidance waits for Go or for the car to drive off. Main thread.
     */
    fun holdPreview() {
        val current = _preview.value ?: return
        if (current.startsAt == null) return
        _preview.value = current.copy(startsAt = null)
        EventLog.log("Navigation: routes touched, waiting for Go")
    }

    /** The driver presses Go on the preview. */
    fun startNow() {
        if (_preview.value != null) previewGo.value = true
    }

    private class Routes(val result: RouteResult, val routes: List<NavRoute> = emptyList())

    /**
     * Routes from [from] through [places] (with up to [alternates] other ways), from the driver's preferences; why
     * none when none could be had (logged).
     */
    private suspend fun fetch(from: MapFix, places: List<Destination>, alternates: Int): Routes {
        val context = appContext ?: return Routes(RouteResult.FAILED)
        _state.value = _state.value?.copy(rerouting = true)
        val settings = LauncherSettings.get(context)
        val server = settings.routeServer.value
        val preferences = settings.routePreferences()
        val routes = try {
            val language = AppLocales.voice(context).toLanguageTag()
            val text = try {
                RouteRequester.request(server, from, places, language, preferences, alternates)
            } catch (e: RouteRefused) {
                // Kept off where possible, never "no route" because of them: the two exclusions are dropped (the rest
                // are only preferences, Valhalla never refuses for them)
                if (!preferences.avoidUnpaved && !preferences.avoidCashTolls) throw e
                val softer = preferences.copy(avoidUnpaved = false, avoidCashTolls = false)
                EventLog.log("Navigation: no route with ${preferences.describe()} (${e.message}), asked again without the exclusions")
                RouteRequester.request(server, from, places, language, softer, alternates)
            }
            val raw = withContext(Dispatchers.Default) { NavRoute.allFromValhalla(text) }.filter { it.size >= 2 }
            if (raw.isEmpty()) throw RouteRefused("an empty route")
            raw.map { withStopNames(context, it, places) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: RouteRefused) {
            EventLog.log("Navigation: no route (${e.message})")
            _state.value = _state.value?.copy(rerouting = false)
            return Routes(RouteResult.NO_ROUTE)
        } catch (e: Exception) {
            // Which one, not its address: the log may be shared
            EventLog.log("Navigation: ${if (server == null) "demo" else "own"} route server not reached (${e.message})")
            _state.value = _state.value?.copy(rerouting = false)
            return Routes(RouteResult.FAILED)
        }
        val asked = preferences.describe().let { if (it.isEmpty()) "" else ", $it" }
        val route = routes.first()
        val others = if (routes.size > 1) ", ${routes.size - 1} other way(s)" else ""
        val lanes = route.maneuvers.count { it.lanes.isNotEmpty() }
        EventLog.log(
            "Navigation: route of ${(route.lengthM / 1000).format1()} km, ${route.maneuvers.size} maneuvers ($lanes with lanes), " +
                "${places.size - 1} stop(s)$asked$others",
        )
        return Routes(RouteResult.FOUND, routes)
    }

    /** [route] followed from its start. */
    private fun begin(route: NavRoute, places: List<Destination>, speakFirst: Boolean) {
        lastIndex = 0
        lastAlong = 0.0
        offRouteFixes = 0
        standingNearSince = 0L
        arrivalJob?.cancel()
        arrivalJob = null
        _planning.value = null
        pace.newRoute(SystemClock.elapsedRealtime())
        val first = route.maneuvers.firstOrNull()
        _state.value = NavState(
            route, route.maneuvers.getOrNull(1) ?: first, 0.0, route.lengthM, pace.remainingS(route, 0.0),
            stop = places.takeIf { it.size > 1 }?.first(),
        )
        // After what was being said (a stop reached), not over it
        if (speakFirst) first?.let { say(it.spokenNow, alert = false, queue = true) }
    }

    /** The arrivals at the stops named and said as stops (the server calls each one a destination). */
    private fun withStopNames(context: Context, route: NavRoute, places: List<Destination>): NavRoute {
        val res = AppLocales.voiceContext(context).resources
        val maneuvers = route.maneuvers.map { m ->
            val place = m.stop?.let { places.getOrNull(it) } ?: return@map m
            m.copy(
                instruction = place.name,
                street = place.name,
                spokenNow = res.getString(R.string.nav_spoken_stop_now, place.name),
                spokenSoon = res.getString(R.string.nav_spoken_stop_soon, place.name),
            )
        }
        return route.withManeuvers(maneuvers)
    }

    private suspend fun onFix(fix: MapFix, places: List<Destination>) {
        val current = _state.value ?: return
        val route = current.route
        val now = SystemClock.elapsedRealtime()
        val speed = max(fix.speedMs?.toDouble() ?: 0.0, 0.0)
        val elapsedS = if (lastFixAt == 0L) 1.0 else ((now - lastFixAt) / 1000.0).coerceAtLeast(1.0)
        lastFixAt = now
        // The car moves on by so much since the last fix: a later part of the route passing close by (the way back
        // on the other carriageway) is not where it is. Long off the route it may have rejoined it anywhere
        val maxAhead = if (offRouteFixes >= OFF_ROUTE_FIXES) Double.MAX_VALUE else RouteProgress.aheadAllowance(speed, elapsedS)
        // The heading only when moving well: crawling in a queue or turning in a car park, it is noise
        val heading = fix.bearing.takeIf { speed > HEADING_MIN_MS }
        val progress = RouteProgress.locate(route, fix.latitude, fix.longitude, lastIndex, maxAhead, heading, lastAlong)

        // Standing a while by the next place: reached, even where the road the route ends on is out of reach (a
        // car park beside it)
        val target = places.first()
        val nearTarget = distanceM(fix.latitude, fix.longitude, target.latitude, target.longitude) < NEAR_PLACE_M
        if (nearTarget && speed < STANDING_MS) {
            if (standingNearSince == 0L) standingNearSince = now
        } else {
            standingNearSince = 0L
        }
        val stoodThere = standingNearSince != 0L && now - standingNearSince >= STOOD_NEAR_MS
        if (stoodThere && places.size > 1) return stopReached(places)

        // Turned round on the route's own road: still on its line, so 45 m away from it would come late (a road test:
        // 12 s after the U-turn). Driving well along it the other way counts as off it
        val wrongWay = progress.againstM < WRONG_WAY_M && progress.offRouteM > progress.againstM + WRONG_WAY_MARGIN_M
        // Off the route for a few fixes in a row: a new one from here, less and less often while it goes on
        if (progress.offRouteM > OFF_ROUTE_M || wrongWay) {
            onRouteSince = 0L
            if (stoodThere) return arrive()
            // An estimate (a tunnel) or a vague fix is no proof, and by the place the car is looking for a spot
            val reliable = fix.source != MapSource.ESTIMATED && (fix.accuracyM ?: 0f) <= OFF_ROUTE_M
            if (!reliable || nearTarget) return
            if (++offRouteFixes >= OFF_ROUTE_FIXES && now >= nextRerouteAt) {
                nextRerouteAt = now + rerouteGap
                rerouteGap = min(rerouteGap * 2, MAX_REROUTE_GAP_MS)
                EventLog.log(if (wrongWay) "Navigation: turned round, a new route" else "Navigation: off the route, a new one")
                // Not the way to start again ("head east, then…"): the next turn is announced as it comes
                route(fix, places, speakFirst = false)
            }
            return
        }
        offRouteFixes = 0
        if (onRouteSince == 0L) onRouteSince = now else if (now - onRouteSince > BACK_ON_ROUTE_MS) rerouteGap = REROUTE_EVERY_MS
        lastIndex = progress.index
        lastAlong = progress.alongM
        val along = progress.alongM
        // The car's own GPS, not the phone's, an estimate or a pretend drive on the bench: what a usual pace is learnt from
        pace.onRoute(route, along, now, carGps = fix.source == MapSource.CAR && !VehicleData.isDemo(VehicleField.Location))
        // A stop reached: off the trip, which brings a route on to the next place
        val toStop = if (places.size > 1 && route.legEnds.size > 1) progress.cumulative[route.legEnds[0]] - along else null
        if (toStop != null && toStop < ARRIVED_M) return stopReached(places)
        val nextIndex = route.maneuvers.indexOfFirst { it.beginIndex > progress.index }
        val next = route.maneuvers.getOrNull(nextIndex)
        val toNext = if (next != null) progress.cumulative[next.beginIndex] - along else 0.0
        val end = progress.cumulative[route.size - 1]
        val remaining = (end - along).coerceAtLeast(0.0)
        val arrived = arrivalJob != null || (toStop == null && (next == null || remaining < ARRIVED_M || stoodThere))
        _state.value = NavState(
            // Valhalla's time for each stretch left, at the pace this driver keeps
            route, next, toNext, remaining, pace.remainingS(route, along), arrived,
            stop = places.takeIf { toStop != null }?.first(), toStopM = toStop ?: 0.0,
        )
        if (arrived) arrive()
        if (next == null) return
        // Spoken twice: well ahead (time to change lanes), then right before
        val pace = max(speed, MIN_SPEED_MS)
        val spoken = SpokenManeuver(next.kind, route.lat(next.beginIndex), route.lon(next.beginIndex))
        if (!spoken.same(spokenSoon) && toNext < max(SOON_MIN_M, pace * SOON_S) && toNext > pace * NOW_S * 2) {
            spokenSoon = spoken
            appContext?.let { say(NavVoice.aheadPhrase(it, toNext, next.spokenSoon), alert = next.kind == ManeuverKind.ARRIVE) }
        }
        if (!spoken.same(spokenNow) && toNext < max(NOW_MIN_M, pace * NOW_S)) {
            spokenNow = spoken
            spokenSoon = spoken
            say(next.spokenNow, alert = next.kind == ManeuverKind.ARRIVE)
        }
    }

    /**
     * Where the map draws the car while it follows the route: on the line, heading along it, when the GPS puts it
     * within [SNAP_M] and going its way (a fix wanders a few metres to either side of the road), [leadM] further on
     * along the line (where the car will be when the map's glide to it ends). Null otherwise: off the route, or no
     * route. Looks from where the guidance last placed the car, so a later part of the route passing close by is not
     * taken. Main thread.
     */
    fun snapToRoute(fix: MapFix, leadM: Double = 0.0): MapFix? {
        val route = _state.value?.route ?: return null
        val speed = max(fix.speedMs?.toDouble() ?: 0.0, 0.0)
        val heading = fix.bearing.takeIf { speed > HEADING_MIN_MS }
        val progress = RouteProgress.locate(route, fix.latitude, fix.longitude, lastIndex, RouteProgress.aheadAllowance(speed, 2.0), heading, lastAlong)
        if (progress.offRouteM > SNAP_M) return null
        if (route !== drawnRoute) {
            drawnRoute = route
            drawnAlong = 0.0
        }
        // Never back along the line by a little: braking, the car shown ahead (the last lead) waits for the car to
        // catch up instead of sliding back. A big step back is a new place on the route, taken as it is
        var along = progress.alongM + leadM
        if (along < drawnAlong && drawnAlong - along < HOLD_BACK_M) along = drawnAlong
        drawnAlong = along
        val (lat, lon, bearing) = route.pointAt(along)
        // Standing, the arrow keeps the way it pointed; moving, the road's way is steadier than the GPS's
        return fix.copy(latitude = lat, longitude = lon, bearing = if (speed > HEADING_MIN_MS) bearing else fix.bearing)
    }

    /** Where along which route the map last drew the car ([snapToRoute]). */
    private var drawnRoute: NavRoute? = null
    private var drawnAlong = 0.0

    /** A maneuver announced: what it is and where, the same in any route that passes there. */
    internal data class SpokenManeuver(val kind: ManeuverKind, val latitude: Double, val longitude: Double) {
        fun same(other: SpokenManeuver?) =
            other != null && other.kind == kind && distanceM(latitude, longitude, other.latitude, other.longitude) < SAME_MANEUVER_M
    }

    private fun stopReached(places: List<Destination>) {
        EventLog.log("Navigation: stop reached")
        standingNearSince = 0L
        appContext?.let { say(AppLocales.voiceContext(it).resources.getString(R.string.nav_spoken_stop_reached, places[1].name), alert = true) }
        // By the place, not its index: the trip may have been changed meanwhile
        Trip.remove(places[0])
    }

    /** The guidance of this trip ended (arrived, ended by the driver, or the car screen gone): its pace kept. */
    private fun keepPace() {
        val context = appContext ?: return
        val record = pace.record(arrivedThisTrip, java.time.LocalDate.now().toString()) ?: return
        PaceHistory.add(context, record)
        EventLog.log(
            "Navigation: pace kept, %.1f km in %.1f min, Valhalla's %.1f min (x%.2f), %s, car GPS %.0f%%".format(
                java.util.Locale.ROOT, record.km, record.realMin, record.valhallaMin, record.ratio,
                if (record.arrived) "arrived" else "not arrived", record.carGpsShare * 100,
            ),
        )
    }

    /** Arrived: the card says so a moment, then the trip is over (also when no more positions come). */
    private fun arrive() {
        if (arrivalJob != null) return
        arrivedThisTrip = true
        EventLog.log("Navigation: arrived")
        // How far off Valhalla's times were, to learn from later trips
        pace.summary()?.let { EventLog.log("Navigation: pace, $it") }
        _state.value = _state.value?.copy(arrived = true)
        arrivalJob = scope.launch {
            delay(ARRIVED_KEEP_MS)
            arrivalJob = null
            Trip.clear()
        }
    }

    /** Says [text] as the voice setting allows: everything, only the arrivals ([alert]), or nothing; never with no screen. */
    private fun say(text: String, alert: Boolean, queue: Boolean = false) {
        val context = appContext ?: return
        if (screens == 0) return
        when (LauncherSettings.get(context).guidanceVoice.value) {
            GuidanceVoice.FULL -> voice?.say(text, queue)
            GuidanceVoice.ALERTS -> if (alert) voice?.say(text, queue)
            GuidanceVoice.MUTE -> Unit
        }
    }

    private fun Double.format1() = "%.1f".format(this)

    private const val OFF_ROUTE_M = 45.0
    private const val OFF_ROUTE_FIXES = 3

    /**
     * The route going the other way this close to the car, and the nearest part going its way farther by the margin:
     * the car turned round on it (the heading is known only when moving well).
     */
    private const val WRONG_WAY_M = 15.0
    private const val WRONG_WAY_MARGIN_M = 10.0
    private const val REROUTE_EVERY_MS = 10_000L
    private const val MAX_REROUTE_GAP_MS = 80_000L

    /** Back on a route this long: the next time it is left, a new route comes quickly again. */
    private const val BACK_ON_ROUTE_MS = 30_000L
    private const val RETRY_MS = 10_000L
    private const val MAX_RETRY_MS = 120_000L
    private const val TRIP_SETTLE_MS = 1_000L

    /** A route preference switched: asked again this soon, a second switch in a row waited for. */
    private const val PREFERENCES_SETTLE_MS = 300L

    /** No trip guided yet in this run of the guidance: the first one is previewed. */
    private const val NOT_GUIDED = -1

    /** The other ways asked for a new trip: three routes at most to choose from, a glance each. */
    private const val ALTERNATES = 2

    /** The preview left alone this long: the chosen route is followed. */
    const val PREVIEW_MS = 10_000L

    /** Faster than this (about 11 km/h), or this far from where the routes were asked: the car is on its way. */
    private const val MOVING_OFF_MS = 3.0f
    private const val MOVED_OFF_M = 40.0
    private const val FRESH_FIX_MS = 10_000L
    private const val GONE_GRACE_MS = 8_000L
    private const val ARRIVED_M = 30.0
    /** The "arrived" card a moment, then the trip is over: longer, it looked like the navigation would not stop. */
    private const val ARRIVED_KEEP_MS = 5_000L

    /** Standing this close to the next place for [STOOD_NEAR_MS]: reached. */
    private const val NEAR_PLACE_M = 80.0
    private const val STOOD_NEAR_MS = 15_000L
    private const val STANDING_MS = 1.5
    private const val HEADING_MIN_MS = 4.0
    private const val MIN_SPEED_MS = 8.0
    private const val SOON_S = 20.0
    private const val SOON_MIN_M = 250.0
    private const val NOW_S = 5.0
    private const val NOW_MIN_M = 40.0

    /** Two routes' maneuvers this close, of the same kind, are the same turn. */
    private const val SAME_MANEUVER_M = 30.0

    /**
     * The GPS this close to the route: the car is on it, drawn on the line. A car GPS is a few metres off (an Audi on a
     * test drive: 95% of its fixes within 5 m of the road); much more, and a car that took another road, or crosses a
     * car park beside it, would still be drawn on the route.
     */
    private const val SNAP_M = 10.0

    /** The car drawn this much ahead along the route at most stays there rather than going back (a lead while braking). */
    private const val HOLD_BACK_M = 30.0
}
