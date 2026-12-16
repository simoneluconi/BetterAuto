package com.simoneluconi.betterauto.car

/** Where a head unit's touch coordinates really are. */
enum class TouchArea {
    /** The touchscreen it declares (how [Viewport.touchToFrame] reads it). */
    DECLARED,

    /** The whole video frame, whatever it declared. */
    FRAME,

    /** The visible part's own pixels, from its top left corner, whatever it declared. */
    VISIBLE,
}

/**
 * The space a head unit's touches really come in. Normally the touchscreen it declares, but two kinds of adapter
 * declare one thing and send another, and a touch shows it:
 * - a Bytelink dongle declared the car's 1024x600 screen and sent touches already in the 1280x720 video, so scaling
 *   them again put a tap low on the screen off its bottom. A touch beyond the declared size but inside the frame can
 *   only mean that: from then on the touches are taken in the frame ([TouchArea.FRAME]);
 * - a box running an OpenAuto receiver asked for 1920x1080 with 360 px of margins and declared a 1920x1080
 *   touchscreen, but sent touches in the 1920x720 it shows, so every tap landed 180 px high. In the frame no touch can
 *   fall in a margin, which the car never shows: one that does means the visible part's pixels ([TouchArea.VISIBLE]).
 *
 * A touchscreen declared exactly as large as the visible part is how Google's own head units do it: kept for good,
 * even when a click lands outside it (the Desktop Head Unit sends its margins' clicks beyond it).
 * The projection remembers what it found for that head unit and starts the next session with it.
 */
class TouchSpace(
    private val declaredWidth: Int,
    private val declaredHeight: Int,
    private val viewport: Viewport,
    remembered: TouchArea = TouchArea.DECLARED,
) {
    private val declaresVisiblePart = !viewport.isFullFrame &&
        declaredWidth == viewport.width && declaredHeight == viewport.height

    /** Where the touches are, as far as they showed. */
    var area = if (declaresVisiblePart) TouchArea.DECLARED else remembered
        private set

    /** Looks at these touch points ([xs], [ys]); true when they showed a new [area], worth remembering. */
    fun observe(xs: IntArray, ys: IntArray): Boolean {
        if (area != TouchArea.DECLARED || declaresVisiblePart || declaredWidth <= 0 || declaredHeight <= 0) return false
        val points = xs.indices
        val frameWidth = viewport.frameWidth
        val frameHeight = viewport.frameHeight
        if ((declaredWidth < frameWidth || declaredHeight < frameHeight) &&
            points.any { xs[it] > declaredWidth || ys[it] > declaredHeight } &&
            points.all { xs[it] in 0..frameWidth && ys[it] in 0..frameHeight }
        ) {
            area = TouchArea.FRAME
            return true
        }
        if (!viewport.isFullFrame && declaredWidth == frameWidth && declaredHeight == frameHeight &&
            points.any { xs[it] < viewport.left || ys[it] < viewport.top } &&
            points.all { xs[it] in 0..viewport.width && ys[it] in 0..viewport.height }
        ) {
            area = TouchArea.VISIBLE
            return true
        }
        return false
    }
}
