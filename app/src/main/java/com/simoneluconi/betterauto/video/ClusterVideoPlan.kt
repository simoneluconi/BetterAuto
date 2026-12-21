package com.simoneluconi.betterauto.video

import kotlin.math.min

/**
 * The video choice for the instrument cluster's screen, beside the main one: the smallest of the car's offers, at
 * most [MAX_FPS] frames a second, and a bitrate for sharp text rather than motion: Standard's at that rate, never
 * under [MIN_BITRATE]. With Light's (2.3 Mbps for a Virtual Cockpit's 1080p) the map's small labels smeared each
 * time it moved, which on a cluster is all the time. Pure, tested on the JVM.
 */
object ClusterVideoPlan {
    /** Frames a second the cluster gets at most: the bits go into sharpness, and some clusters show no more. */
    const val MAX_FPS = 15

    /** Thin lines and small text stay sharp while the map moves; below every link's ceiling (4 Mbps and up). */
    const val MIN_BITRATE = 3_000_000

    /** From the [offers] the car [accepted] (their indices; none listed means any); null when none was accepted. */
    fun plan(offers: List<VideoOffer>, accepted: List<Int>, wireless: Boolean): VideoPlan? {
        val candidates = if (accepted.isEmpty()) offers else accepted.mapNotNull { i -> offers.firstOrNull { it.index == i } }
        val chosen = candidates.minByOrNull { it.pixels } ?: return null
        val fps = min(chosen.fps, MAX_FPS)
        val bitrate = maxOf(VideoPlanner.bitrate(chosen.width, chosen.height, fps, VideoQuality.STANDARD, wireless), MIN_BITRATE)
        return VideoPlan(chosen, fps, bitrate)
    }
}
