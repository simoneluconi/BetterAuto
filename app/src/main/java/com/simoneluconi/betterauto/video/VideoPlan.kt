package com.simoneluconi.betterauto.video

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How much picture the phone sends the car ("Video quality"): the biggest resolution the car offers up to
 * [maxShortSide] on its short side, and the frame rate. Standard and Light send 30 frames a second over WiFi, where
 * the link is shared and slower than a cable.
 */
enum class VideoQuality(val maxShortSide: Int) { LIGHT(720), STANDARD(1080), HIGH(2160) }

/** One of the car's video configurations, as the choice needs it: its index, frame, frame rate and visible part. */
data class VideoOffer(
    val index: Int,
    val width: Int,
    val height: Int,
    val fps: Int,
    val visibleWidth: Int = width,
    val visibleHeight: Int = height,
) {
    val shortSide get() = min(width, height)
    val pixels get() = width.toLong() * height
    val visibleAspect get() = visibleWidth.toFloat() / visibleHeight.coerceAtLeast(1)
}

/** The configuration to start (its index in the car's list), and how the encoder runs: frames a second, bits a second. */
data class VideoPlan(val offer: VideoOffer, val fps: Int, val bitrate: Int) {
    val index get() = offer.index
}

/** The choice of a video configuration and of the encoder's rate. Pure, tested on the JVM. */
object VideoPlanner {
    /**
     * From the [offers] the car [accepted] (their indices; none listed means any), the plan for [quality]:
     * - only the ones whose visible part has the shape of the biggest one's: a car listed a small size of another
     *   shape, which would come out stretched;
     * - of those the biggest within the quality's short side (the smallest if none is), and of equal sizes the one
     *   whose frame rate is the one wanted, then the car's first.
     * Null when no offer was accepted.
     */
    fun plan(offers: List<VideoOffer>, accepted: List<Int>, quality: VideoQuality, wireless: Boolean): VideoPlan? {
        val candidates = if (accepted.isEmpty()) offers else accepted.mapNotNull { i -> offers.firstOrNull { it.index == i } }
        val biggest = candidates.maxByOrNull { it.pixels } ?: return null
        val sameShape = candidates.filter { abs(it.visibleAspect / biggest.visibleAspect - 1f) <= SAME_SHAPE }
        val wantedFps = wantedFps(quality, wireless)
        val fitting = sameShape.filter { it.shortSide <= quality.maxShortSide }
        val size = fitting.maxOfOrNull { it.pixels } ?: sameShape.minOf { it.pixels }
        val ofSize = sameShape.filter { it.pixels == size }
        val chosen = ofSize.firstOrNull { it.fps == wantedFps } ?: ofSize.first()
        val fps = min(chosen.fps, wantedFps)
        return VideoPlan(chosen, fps, bitrate(chosen.width, chosen.height, fps, quality, wireless))
    }

    /** One plan for an offer chosen elsewhere (a debug choice), at [quality]'s rates. */
    fun planFor(offer: VideoOffer, quality: VideoQuality, wireless: Boolean): VideoPlan {
        val fps = min(offer.fps, wantedFps(quality, wireless))
        return VideoPlan(offer, fps, bitrate(offer.width, offer.height, fps, quality, wireless))
    }

    private fun wantedFps(quality: VideoQuality, wireless: Boolean) = when (quality) {
        VideoQuality.LIGHT -> 30
        VideoQuality.STANDARD -> if (wireless) 30 else 60
        VideoQuality.HIGH -> 60
    }

    /**
     * Bits a second for the encoder: an eighth of a bit per pixel and frame, which keeps the car's screen sharp
     * (Light 60% of it), within a ceiling by size, lower over WiFi: past it the picture gains little, and a link
     * that can't carry it makes frames wait, then the screen freeze.
     */
    fun bitrate(width: Int, height: Int, fps: Int, quality: VideoQuality, wireless: Boolean): Int {
        val wanted = width.toLong() * height * fps / 8 * (if (quality == VideoQuality.LIGHT) 0.6 else 1.0)
        val short = min(width, height)
        val bySize = when {
            short <= 480 -> 4_000_000
            short <= 720 -> 8_000_000
            short <= 1080 -> 12_000_000
            short <= 1440 -> 16_000_000
            else -> 24_000_000
        }
        val ceiling = if (wireless) min(bySize, if (quality == VideoQuality.HIGH) WIRELESS_HIGH else WIRELESS) else bySize
        return wanted.roundToInt().coerceIn(min(FLOOR, ceiling), ceiling)
    }

    /** Visible parts this close in shape (5%) count as the same screen. */
    private const val SAME_SHAPE = 0.05f
    private const val FLOOR = 1_500_000
    private const val WIRELESS = 8_000_000
    private const val WIRELESS_HIGH = 12_000_000
}
