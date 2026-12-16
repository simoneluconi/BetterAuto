package com.simoneluconi.betterauto.car

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** A head unit's touch point to frame pixels: `frame = offset + scale * touch`, on each axis. */
data class TouchMap(val scaleX: Float, val offsetX: Float, val scaleY: Float, val offsetY: Float) {
    fun toFrame(x: Float, y: Float): Pair<Float, Float> = offsetX + scaleX * x to offsetY + scaleY * y

    /** For the touch memory: four numbers, written the same whatever the phone's language. */
    fun encode(): String = String.format(Locale.ROOT, "%.5f,%.2f,%.5f,%.2f", scaleX, offsetX, scaleY, offsetY)

    companion object {
        fun decode(text: String?): TouchMap? {
            val n = text?.split(",")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 4 } ?: return null
            return TouchMap(n[0], n[1], n[2], n[3])
        }

        /** How [area] reads the touches of a [declaredWidth] x [declaredHeight] touchscreen over [viewport]. */
        fun of(area: TouchArea, declaredWidth: Int, declaredHeight: Int, viewport: Viewport): TouchMap {
            fun from(origin: Pair<Float, Float>, far: Pair<Float, Float>, w: Int, h: Int) =
                TouchMap((far.first - origin.first) / w, origin.first, (far.second - origin.second) / h, origin.second)
            return when (area) {
                TouchArea.DECLARED -> if (declaredWidth <= 0 || declaredHeight <= 0) TouchMap(1f, 0f, 1f, 0f) else from(
                    viewport.touchToFrame(0f, 0f, declaredWidth, declaredHeight),
                    viewport.touchToFrame(declaredWidth.toFloat(), declaredHeight.toFloat(), declaredWidth, declaredHeight),
                    declaredWidth, declaredHeight,
                )
                TouchArea.FRAME -> TouchMap(1f, 0f, 1f, 0f)
                TouchArea.VISIBLE -> TouchMap(1f, viewport.left.toFloat(), 1f, viewport.top.toFloat())
            }
        }
    }
}

/**
 * Touch calibration: two targets on the car screen, the head unit's raw points for them, and how its touches must be
 * read. Only asked of cars that leave a doubt ([needed]): Google's head units declare a touchscreen exactly as large
 * as the part of the picture they show and send their touches in it, and with such a car there is nothing to ask.
 * Adapters that declare something else (a Bytelink dongle, an OpenAuto box, see [TouchSpace]) send their touches in
 * one of a few known ways, so the taps first pick the known way that puts both where they belong; a finger is never
 * exact, and a known way is exact everywhere. Only when none fits is the way measured from the two taps used.
 */
object TouchCalibration {
    /** Where the two targets are, as fractions of the visible part inside its insets: far apart on both axes. */
    val Targets = listOf(0.2f to 0.25f, 0.8f to 0.75f)

    /** Whether a car with this touchscreen and this picture leaves a doubt about where its touches are. */
    fun needed(declaredWidth: Int, declaredHeight: Int, viewport: Viewport): Boolean =
        declaredWidth > 0 && declaredHeight > 0 && !(declaredWidth == viewport.width && declaredHeight == viewport.height)

    /** The targets in frame pixels, where the launcher draws them. */
    fun targets(viewport: Viewport): List<Pair<Float, Float>> {
        val insets = viewport.insets
        val left = viewport.left + insets.left
        val top = viewport.top + insets.top
        val width = viewport.width - insets.left - insets.right
        val height = viewport.height - insets.top - insets.bottom
        return Targets.map { (fx, fy) -> left + fx * width to top + fy * height }
    }

    /** What two taps said: a known [area], or null when the map was measured from the taps. */
    data class Result(val map: TouchMap, val area: TouchArea?)

    /**
     * How touches must be read, from the raw points [raw] the head unit sent for [targets] (frame pixels), or null
     * when the taps make no sense (one missed its target): the calibration then asks again.
     */
    fun solve(
        targets: List<Pair<Float, Float>>,
        raw: List<Pair<Float, Float>>,
        declaredWidth: Int,
        declaredHeight: Int,
        viewport: Viewport,
    ): Result? {
        if (targets.size != 2 || raw.size != 2) return null
        // A finger lands within a few millimetres: about 6% of the screen's short side, never less than 24 px
        val tolerance = max(24f, 0.06f * min(viewport.width, viewport.height))
        fun error(map: TouchMap) = raw.indices.maxOf { i ->
            val (x, y) = map.toFrame(raw[i].first, raw[i].second)
            hypot(x - targets[i].first, y - targets[i].second)
        }
        val best = TouchArea.entries
            .map { it to TouchMap.of(it, declaredWidth, declaredHeight, viewport) }
            .minBy { error(it.second) }
        if (error(best.second) <= tolerance) return Result(best.second, best.first)

        // None of the known ways: measured, if the taps lie apart and the scale is one a touchscreen can have
        val rawDx = raw[1].first - raw[0].first
        val rawDy = raw[1].second - raw[0].second
        if (abs(rawDx) < MIN_SPREAD || abs(rawDy) < MIN_SPREAD) return null
        val scaleX = (targets[1].first - targets[0].first) / rawDx
        val scaleY = (targets[1].second - targets[0].second) / rawDy
        if (scaleX !in SCALES || scaleY !in SCALES) return null
        val map = TouchMap(scaleX, targets[0].first - scaleX * raw[0].first, scaleY, targets[0].second - scaleY * raw[0].second)
        return Result(map, null)
    }

    /** Two taps closer than this (raw units) say nothing about the scale. */
    private const val MIN_SPREAD = 40f

    /**
     * Scales a touchscreen can have against its picture (a digitizer counting to 4095 over 720 pixels is 0.18);
     * outside them, or backwards, a tap missed its target.
     */
    private val SCALES = 0.05f..20f
}
