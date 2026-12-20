package com.simoneluconi.betterauto.ui.cluster

import com.simoneluconi.betterauto.car.Viewport
import kotlin.math.min

/** A rectangle in frame pixels. */
data class ClusterArea(val left: Int, val top: Int, val width: Int, val height: Int)

/**
 * Where and how big the cluster screen draws: inside the part of the frame the car shows, less its insets, at a
 * scale that fits a [DESIGN_WIDTH] x [DESIGN_HEIGHT] dp layout whatever the cluster's size (a wide Virtual Cockpit
 * area, a small 800x480 one). Pure, tested on the JVM.
 */
object ClusterLayout {
    /** The smallest space (dp) the cluster's content is laid out for: a turn card or a clock fits in it. */
    const val DESIGN_WIDTH = 480f
    const val DESIGN_HEIGHT = 300f

    /** Never smaller than this many pixels a dp, whatever a car declares: the text stays readable. */
    private const val MIN_SCALE = 0.5f

    /** The visible part of [viewport] less its insets; the whole visible part if the insets leave nothing. */
    fun area(viewport: Viewport): ClusterArea {
        val i = viewport.insets
        val width = viewport.width - i.left - i.right
        val height = viewport.height - i.top - i.bottom
        return if (width > 0 && height > 0) ClusterArea(viewport.left + i.left, viewport.top + i.top, width, height)
        else ClusterArea(viewport.left, viewport.top, viewport.width, viewport.height)
    }

    /** Pixels a dp for an area of [width] x [height] pixels. */
    fun scale(width: Int, height: Int): Float =
        min(width / DESIGN_WIDTH, height / DESIGN_HEIGHT).coerceAtLeast(MIN_SCALE)
}
