package com.simoneluconi.betterauto.ui.launcher

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.car.DayNight
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import java.time.LocalTime

/**
 * Whether the car screen shows its night palette, by the theme setting: Auto as [DayNight] decides it (the car where
 * it can be believed, the sun, the schedule), the schedule's hours, or always day or night. [logAs] names the screen
 * in the log line of each change (the main one, the cluster's).
 */
@Composable
internal fun rememberNight(
    context: Context, settings: LauncherSettings, mode: ThemeMode, carNight: Boolean?, logAs: String = "Theme",
): Boolean {
    val headUnit by CarState.headUnit.collectAsStateWithLifecycle()
    val from by settings.nightFrom.collectAsStateWithLifecycle()
    val until by settings.nightUntil.collectAsStateWithLifecycle()
    // A car saying "night" makes its "day" believable from now on
    LaunchedEffect(carNight, headUnit) {
        if (carNight == true) DayNight.carSaidNight(context, headUnit)
    }
    // Where the sun is reckoned: the places the car's GPS (or the phone's, while a map shows) goes through
    LaunchedEffect(Unit) {
        merge(
            VehicleData.snapshot.map { s -> s.position?.value?.let { it.latitude to it.longitude } },
            MapLocation.fix.map { f -> f?.let { it.latitude to it.longitude } },
        ).filterNotNull().distinctUntilChanged().collect { (lat, lon) -> DayNight.rememberPlace(context, lat, lon) }
    }
    // Every minute, so the sun and the schedule move on
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
            value = System.currentTimeMillis()
        }
    }
    val believed = remember(headUnit, carNight) { DayNight.believed(context, headUnit) }
    val minute = remember(now) { LocalTime.now().let { it.hour * 60 + it.minute } }
    val place = remember(now) { DayNight.place(context) }
    val night = when (mode) {
        ThemeMode.AUTO -> DayNight.autoNight(carNight, believed, place, now, minute, from, until)
        ThemeMode.SCHEDULE -> DayNight.inSchedule(minute, from, until)
        ThemeMode.DAY -> false
        ThemeMode.NIGHT -> true
    }
    // Why the screen went dark or light, for a log where it did at the wrong time
    val reason = when {
        mode != ThemeMode.AUTO -> mode.name.lowercase()
        carNight == true || (carNight == false && believed) -> "the car"
        place != null -> "the sun"
        else -> "the schedule"
    }
    LaunchedEffect(night, reason) { EventLog.log("$logAs: ${if (night) "night" else "day"}, by $reason") }
    return night
}

private const val MINUTE_MS = 60_000L
