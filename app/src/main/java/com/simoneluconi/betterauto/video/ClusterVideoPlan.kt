package com.simoneluconi.betterauto.video

import kotlin.math.min

/**
 * The video choice for the instrument cluster's screen, beside the main one: the smallest of the car's offers
 * (a cluster rarely shows more than a calm card or two), at most [MAX_FPS] frames a second and Light's bitrate, so
 * the second encoder takes little from the main screen and the link. Pure, tested on the JVM.
 */
object ClusterVideoPlan {
    /** Frames a second the cluster gets at most: its content changes seldom, and some clusters show no more. */
    const val MAX_FPS = 15

    /** From the [offers] the car [accepted] (their indices; none listed means any); null when none was accepted. */
    fun plan(offers: List<VideoOffer>, accepted: List<Int>, wireless: Boolean): VideoPlan? {
        val candidates = if (accepted.isEmpty()) offers else accepted.mapNotNull { i -> offers.firstOrNull { it.index == i } }
        val chosen = candidates.minByOrNull { it.pixels } ?: return null
        val fps = min(chosen.fps, MAX_FPS)
        return VideoPlan(chosen, fps, VideoPlanner.bitrate(chosen.width, chosen.height, fps, VideoQuality.LIGHT, wireless))
    }
}
