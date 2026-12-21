package com.simoneluconi.betterauto.ui.cluster

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.Viewport
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.launcher.rememberNight
import com.simoneluconi.betterauto.ui.map.CarMap
import com.simoneluconi.betterauto.ui.map.CarMapState
import com.simoneluconi.betterauto.ui.map.ManeuverCard
import com.simoneluconi.betterauto.ui.map.MapAttribution
import com.simoneluconi.betterauto.ui.theme.CarTheme

/**
 * The instrument cluster's screen: our map, following the car, edge to edge over the whole part the car shows
 * ([viewport]). Its insets are what the cluster's own dials and tiles may cover, and an Audi's Virtual Cockpit cuts
 * a window of another size in each of its views without telling us: so the map fills everything, and what matters
 * (the car, the turn card, the credits) stays inside the insets. The next maneuver only while a navigation runs and
 * the car does not draw the turn itself (it does when it takes our turn-by-turn, [CarState.turnByTurnInCluster]):
 * what the cluster already shows is not repeated. Day or night as the main screen, nothing to press.
 */
@Composable
fun ClusterContent(viewport: Viewport) {
    val context = LocalContext.current
    val settings = remember { LauncherSettings.get(context) }
    val area = remember(viewport) { ClusterLayout.area(viewport) }
    val scale = remember(area) { ClusterLayout.scale(area.width, area.height) }
    val formatChoice by settings.formatRegion.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val formatLocale = remember(formatChoice, configuration) { AppLocales.formats(context) }
    val pattern by ClusterTestPattern.mode.collectAsStateWithLifecycle()
    if (pattern != ClusterTestPattern.Mode.OFF) {
        ClusterTestPatternView(pattern, viewport, area)
        return
    }
    // Black only outside the part the car shows
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CompositionLocalProvider(
            LocalDensity provides Density(scale, fontScale = 1f),
            LocalFormatLocale provides formatLocale,
        ) {
            // Day and night as the main screen has them: the car's own signal first (a cluster turns dark with the
            // headlights), the setting, the sun
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            val carNight by CarState.nightMode.collectAsStateWithLifecycle()
            val night = rememberNight(context, settings, themeMode, carNight, logAs = "Cluster theme")
            CarTheme(night = night, album = null) {
                ClusterMap(settings, viewport, area, scale)
                // The overlays inside the insets: what the cluster's dials and tiles leave free
                Box(
                    Modifier
                        .offset { IntOffset(area.left, area.top) }
                        .size((area.width / scale).dp, (area.height / scale).dp),
                ) {
                    val nav by Navigation.state.collectAsStateWithLifecycle()
                    val carDrawsTurn by CarState.turnByTurnInCluster.collectAsStateWithLifecycle()
                    val current = nav
                    if (current != null && !carDrawsTurn) {
                        ManeuverCard(current, Modifier.align(Alignment.TopStart).padding(OVERLAY_MARGIN), compact = true)
                    }
                    MapAttribution(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
                }
            }
        }
    }
}

/**
 * The map as the home widget has it (orientation, zoom with speed), a step farther: over the whole [viewport], the
 * car kept in [area] (the part the insets leave).
 */
@Composable
private fun ClusterMap(settings: LauncherSettings, viewport: Viewport, area: ClusterArea, scale: Float) {
    val orientation by settings.mapOrientation.collectAsStateWithLifecycle()
    val zoom by settings.mapZoom.collectAsStateWithLifecycle()
    val autoZoom by settings.mapAutoZoom.collectAsStateWithLifecycle()
    val state = remember { CarMapState(zoom.level - 1, tilt = TILT) }
    LaunchedEffect(zoom) { state.setDefaultZoom(zoom.level - 1) }
    LaunchedEffect(viewport, area) {
        val left = area.left - viewport.left
        val top = area.top - viewport.top
        state.setFocusInsets(left, top, viewport.width - left - area.width, viewport.height - top - area.height)
    }
    CarMap(
        state, orientation, interactive = false,
        Modifier
            .offset { IntOffset(viewport.left, viewport.top) }
            .size((viewport.width / scale).dp, (viewport.height / scale).dp),
        corner = 0.dp, arrow = 50.dp, autoZoom = autoZoom,
    )
}

/** Between the turn card and the edges of the free part. */
private val OVERLAY_MARGIN = 14.dp

/** A little more tilted than the home widget: a cluster's map looks ahead, like the car's own. */
private const val TILT = 40.0
