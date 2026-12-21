package com.simoneluconi.betterauto.projection

import android.content.Context
import android.view.Surface
import com.simoneluconi.betterauto.car.Viewport

/**
 * What a video channel draws into the encoder's surface: the launcher on the car's main screen ([Projection]), or the
 * instrument cluster's own screen ([ClusterScreen]). All calls may come from any thread.
 */
interface CarScreen {
    val context: Context

    /**
     * Shows the screen on [surface], a [width] x [height] frame at [densityDpi], of which the car shows [viewport]
     * (margins, insets, pixel shape).
     */
    fun start(surface: Surface, width: Int, height: Int, densityDpi: Int, viewport: Viewport)

    fun stop()

    /** False while the car shows its own picture there: nothing is drawn; true brings it back up to date. */
    fun setActive(active: Boolean)

    /** Draws once more although nothing changed: a live pipeline then hands out a frame. */
    fun redraw()

    /** The screen's state for the log, when it gives no frames. */
    fun describe(): String

    /** Calls [action] (on the main thread) each time the picture stops changing; screens that don't tell ignore it. */
    fun onStill(action: () -> Unit) = Unit
}
