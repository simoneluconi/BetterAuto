package com.simoneluconi.betterauto.car

/**
 * The space a head unit's touches really come in. Normally the touchscreen it declares; but a Bytelink dongle declared
 * the car's 1024x600 screen and sent touches already in the 1280x720 video, so scaling them again put a tap low on
 * the screen off its bottom. A touch beyond the declared size but inside the frame can only mean that: from then on
 * the touches are taken in the frame's own space. The projection remembers it for that head unit, and starts the next
 * session with [inFrame] already true.
 */
class TouchSpace(private val declaredWidth: Int, private val declaredHeight: Int, inFrame: Boolean = false) {
    /** True once the touches showed they are in the frame's space. */
    var inFrame = inFrame
        private set

    /**
     * The size to scale these touch points ([xs], [ys]) from, for a [frameWidth] x [frameHeight] frame; it switches
     * to the frame the first time a point lies beyond the declared touchscreen and inside the frame.
     */
    fun size(xs: IntArray, ys: IntArray, frameWidth: Int, frameHeight: Int): Pair<Int, Int> {
        if (!inFrame && declaredWidth > 0 && declaredHeight > 0 &&
            (declaredWidth < frameWidth || declaredHeight < frameHeight) &&
            xs.indices.any { xs[it] > declaredWidth || ys[it] > declaredHeight } &&
            xs.indices.all { xs[it] <= frameWidth && ys[it] <= frameHeight }
        ) inFrame = true
        return if (inFrame) frameWidth to frameHeight else declaredWidth to declaredHeight
    }
}
