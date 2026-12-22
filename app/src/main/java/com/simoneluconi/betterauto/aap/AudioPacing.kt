package com.simoneluconi.betterauto.aap

/**
 * How much music may be on its way to the car: sent but not acknowledged yet (the car acks as it plays),
 * plus what waits on the phone. The car's window counts messages, and a message carries whatever was
 * captured while waiting: after one slow ack the messages grew and the delay stayed (an Audi MMX2 through a
 * wireless dongle went from 0.5 to 0.8 s and never came back), so a video in a phone app ran ahead of its
 * sound. Here the audio ahead is bounded in time: the sender waits while [roomBytes] is used up, and the
 * audio beyond [latencyLimitBytes] is dropped, which brings the delay back after a hiccup.
 *
 * A car that wants more ahead (no ack while we hold the allowance, or drops again and again) gets it, a
 * step at a time; a calm half minute takes a step back. Not thread-safe: callers hold one lock. Pure, for tests.
 *
 * Over a network ([Limits.NETWORK]) the car's acks stall for up to a second at a time (an Audi's own wireless Android
 * Auto on its 2.4 GHz hotspot): with the allowance on its way, the audio waiting on the phone passed the margin
 * within 150 ms and was dropped, a gap at every stall. There a whole stall may wait, and the allowance grows
 * further and faster; a steady link keeps the same small delay. What waited stays as delay (the car plays at the
 * pace it is fed), harmless for music but not under a picture: [use] switches back to the tight limits there.
 */
internal class AudioPacing(private val bytesPerMs: Double, limits: Limits = Limits.CABLE) {
    /** The limits in force; [use] changes them. */
    var limits = limits
        private set

    /** How far the allowance may grow, by how much at a time, and how much may wait on the phone beyond it. */
    internal data class Limits(val maxMs: Int, val stepMs: Int, val marginMs: Int) {
        companion object {
            val CABLE = Limits(MAX_MS, STEP_MS, MARGIN_MS)
            val NETWORK = Limits(NETWORK_MAX_MS, NETWORK_STEP_MS, NETWORK_MARGIN_MS)
        }
    }

    private val sizes = ArrayDeque<Int>()

    /** Bytes sent and not acknowledged yet. */
    var inFlightBytes = 0
        private set

    /** Audio allowed on its way to the car, ms. */
    var allowanceMs = BASE_MS
        private set

    private var lastTroubleAt = 0L
    private var lastLoosenAt = Long.MIN_VALUE / 2

    /**
     * How long it must stay calm before a step back. A step back followed by trouble within [CALM_MS] was one too
     * many for this link: it waits twice as long before trying again, up to [MAX_CALM_MS]. A car that acks late
     * (through a dongle, with the phone on its Bluetooth) dropped 20 ms every 30 to 60 s, each step back undone.
     */
    var calmMs = CALM_MS
        private set
    private var lastTightenAt = Long.MIN_VALUE / 2

    val inFlightMs: Int get() = (inFlightBytes / bytesPerMs).toInt()

    /** Bytes that may still go out now; at least one message always may when nothing is out. */
    fun roomBytes(): Int = if (sizes.isEmpty()) Int.MAX_VALUE else (allowanceMs * bytesPerMs).toInt() - inFlightBytes

    /** Sent plus waiting above this: the oldest waiting audio goes. */
    fun latencyLimitBytes(): Int = ((allowanceMs + limits.marginMs) * bytesPerMs).toInt()

    fun sent(bytes: Int) {
        sizes.addLast(bytes)
        inFlightBytes += bytes
    }

    fun acked(messages: Int) {
        repeat(messages) { inFlightBytes -= sizes.removeFirstOrNull() ?: return }
    }

    /** A new stream: the car dropped what it had. */
    fun reset() {
        sizes.clear()
        inFlightBytes = 0
    }

    /** The car showed it needs more ahead: one step more, at most once per [LOOSEN_GAP_MS]. Returns true if changed. */
    fun loosen(nowMs: Long): Boolean {
        lastTroubleAt = nowMs
        if (nowMs - lastTightenAt < CALM_MS) {
            calmMs = (calmMs * 2).coerceAtMost(MAX_CALM_MS)
            lastTightenAt = Long.MIN_VALUE / 2
        }
        if (allowanceMs >= limits.maxMs || nowMs - lastLoosenAt < LOOSEN_GAP_MS) return false
        allowanceMs = (allowanceMs + limits.stepMs).coerceAtMost(limits.maxMs)
        lastLoosenAt = nowMs
        return true
    }

    /**
     * Other limits from now on: the allowance is brought within the new ones at once, and [latencyLimitBytes]
     * follows, so the caller's next trim drops what waits beyond them. Returns true if they changed.
     */
    fun use(newLimits: Limits): Boolean {
        if (newLimits == limits) return false
        limits = newLimits
        allowanceMs = allowanceMs.coerceAtMost(newLimits.maxMs)
        return true
    }

    /** After [calmMs] without trouble, one step back toward [BASE_MS]. Returns true if changed. */
    fun tighten(nowMs: Long): Boolean {
        if (allowanceMs <= BASE_MS || nowMs - lastTroubleAt < calmMs) return false
        allowanceMs = (allowanceMs - limits.stepMs).coerceAtLeast(BASE_MS)
        lastTroubleAt = nowMs
        lastTightenAt = nowMs
        return true
    }

    companion object {
        const val BASE_MS = 300
        const val STEP_MS = 100
        const val MAX_MS = 1000

        /** Waiting audio on top of the allowance: one ack's worth, so a steady stream never drops. */
        const val MARGIN_MS = 150

        /** Over a network: a stall of a second waits instead of being dropped; up to 2 s ahead, 250 ms a step. */
        const val NETWORK_MARGIN_MS = 1000
        const val NETWORK_MAX_MS = 2000
        const val NETWORK_STEP_MS = 250

        /** No ack for this long while the allowance is used up: the car waits for more before it plays. */
        const val STALL_MS = 500L
        const val LOOSEN_GAP_MS = 2_000L
        const val CALM_MS = 30_000L
        const val MAX_CALM_MS = 240_000L
    }
}
