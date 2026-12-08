package com.simoneluconi.betterauto

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.projection.Projection
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.util.Locale

/**
 * Debug: how far behind the car the map shows it, during a [TripReplay]. Ten times a second the map's centre (where
 * the camera follows the car) is compared with where the replayed car is at that moment, between the position
 * before and the one after; the lag is how long ago the car was where the map shows it. Logged every 30 s while
 * moving, and in all at the end. Only the phone's part: the car's GPS age and the video to the car come on top.
 */
object MapLagProbe {
    private val main = Handler(Looper.getMainLooper())
    private var map: MapLibreMap? = null
    private var running = false
    private val window = ArrayList<Sample>()
    private val all = ArrayList<Sample>()
    private var windowStart = 0L

    private class Sample(val lagS: Double, val behindM: Double, val speedMs: Double, val fedM: Double)

    fun start() {
        if (running) return
        running = true
        map = null
        window.clear()
        all.clear()
        windowStart = SystemClock.uptimeMillis()
        EventLog.log("Debug: map lag probe on")
        main.post(::tick)
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacksAndMessages(null)
        EventLog.log("Debug: map lag in all, ${summary(all)}")
        map = null
    }

    private fun tick() {
        if (!running) return
        main.postDelayed(::tick, TICK_MS)
        val map = map ?: run { findMap(); return }
        val target = map.cameraPosition.target ?: return
        val now = SystemClock.uptimeMillis()
        val truth = TripReplay.truthAt(now) ?: return
        val before = TripReplay.truthAt(now - 1000) ?: return
        val speed = distanceM(before.first, before.second, truth.first, truth.second)
        if (speed < MIN_SPEED_MS) return
        // How long ago the car was where the map shows it: the closest moment, a tenth of a second at a time
        var best = Double.MAX_VALUE
        var lag = 0.0
        for (k in 0..MAX_LAG_STEPS) {
            val then = TripReplay.truthAt(now - k * STEP_MS) ?: break
            val d = distanceM(target.latitude, target.longitude, then.first, then.second)
            if (d < best) {
                best = d
                lag = k * STEP_MS / 1000.0
            }
        }
        // The last position given to the map (snapped to the route or road): what it glides to
        val fed = map.locationComponent.lastKnownLocation
        val fedM = fed?.let { distanceM(target.latitude, target.longitude, it.latitude, it.longitude) } ?: Double.NaN
        val sample = Sample(lag, distanceM(target.latitude, target.longitude, truth.first, truth.second), speed, fedM)
        window += sample
        all += sample
        if (now - windowStart >= WINDOW_MS) {
            if (window.isNotEmpty()) EventLog.log("Debug: map lag, ${summary(window)}")
            window.clear()
            windowStart = now
        }
    }

    private fun summary(samples: List<Sample>): String {
        if (samples.isEmpty()) return "no samples (not moving, or no replay)"
        val lags = samples.map { it.lagS }.sorted()
        val behind = samples.map { it.behindM }.sorted()
        val fed = samples.map { it.fedM }.filter { !it.isNaN() }.sorted()
        fun List<Double>.at(q: Double) = this[((size - 1) * q).toInt()]
        return String.format(
            Locale.ROOT,
            "%d samples at %.0f km/h: %.2f s behind (median), 90%% %.2f s; %.0f m from the car (median), 90%% %.0f m; " +
                "%.0f m from the last position given to the map (median)",
            samples.size, samples.map { it.speedMs }.average() * 3.6, lags.at(0.5), lags.at(0.9), behind.at(0.5), behind.at(0.9),
            if (fed.isEmpty()) Double.NaN else fed.at(0.5),
        )
    }

    /** The map on the car screen (the biggest one shown: the Map section's, not a widget's). */
    private fun findMap() {
        val root = Projection.active?.window?.decorView ?: return
        val views = ArrayList<MapView>()
        fun walk(v: View) {
            if (v is MapView && v.isShown) views += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        val view = views.maxByOrNull { it.width * it.height } ?: return
        view.getMapAsync { map = it }
    }

    private const val TICK_MS = 100L
    private const val STEP_MS = 50L
    private const val MAX_LAG_STEPS = 100
    private const val WINDOW_MS = 30_000L
    private const val MIN_SPEED_MS = 3.0
}
