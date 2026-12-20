package com.simoneluconi.betterauto.ui.cluster

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalDensity
import com.simoneluconi.betterauto.car.Viewport
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.map.ManeuverCard
import com.simoneluconi.betterauto.ui.theme.CarTheme
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.widgets.Clock12
import com.simoneluconi.betterauto.ui.widgets.Clock24
import com.simoneluconi.betterauto.ui.widgets.is24Hours
import com.simoneluconi.betterauto.ui.widgets.rememberMinute

/**
 * The instrument cluster's screen. A first, minimal one to prove the second stream: the next maneuver while a
 * navigation runs, otherwise the time. Drawn inside the part the car shows ([viewport]), less its insets, always in
 * the night colours (a cluster is dark), with nothing to press.
 */
@Composable
fun ClusterContent(viewport: Viewport) {
    val context = LocalContext.current
    val area = remember(viewport) { ClusterLayout.area(viewport) }
    val scale = remember(area) { ClusterLayout.scale(area.width, area.height) }
    val formatChoice by remember { LauncherSettings.get(context).formatRegion }.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    val formatLocale = remember(formatChoice, configuration) { AppLocales.formats(context) }
    // The margins stay black, as on the main screen
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        CompositionLocalProvider(
            LocalDensity provides Density(scale, fontScale = 1f),
            LocalFormatLocale provides formatLocale,
        ) {
            CarTheme(night = true, album = null) {
                Box(
                    Modifier
                        .offset { IntOffset(area.left, area.top) }
                        .size((area.width / scale).dp, (area.height / scale).dp)
                        .background(LocalCarColors.current.bg),
                    contentAlignment = Alignment.Center,
                ) {
                    val nav by Navigation.state.collectAsStateWithLifecycle()
                    val current = nav
                    if (current != null) ManeuverCard(current) else ClusterClock()
                }
            }
        }
    }
}

/** The time, 12 or 24 hours as the launcher's clock setting says. */
@Composable
private fun ClusterClock() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val now = rememberMinute()
    val style by remember { LauncherSettings.get(context).clockStyle }.collectAsStateWithLifecycle()
    val h24 = is24Hours(style, context, LocalFormatLocale.current)
    CarLabel(now.format(if (h24) Clock24 else Clock12), 96.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true)
}
