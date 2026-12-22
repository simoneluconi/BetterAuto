package com.simoneluconi.betterauto.aap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPacingTest {
    // 48 kHz, 16-bit stereo
    private val bytesPerMs = 192.0
    private fun ms(n: Int) = (n * bytesPerMs).toInt()

    @Test
    fun audioAheadStaysWithinTheAllowanceWhateverTheMessageSize() {
        val pace = AudioPacing(bytesPerMs)
        assertEquals(Int.MAX_VALUE, pace.roomBytes())
        // Larger messages after a slow ack fill the allowance sooner instead of adding delay
        pace.sent(ms(150))
        pace.sent(ms(150))
        assertTrue(pace.roomBytes() <= 0)
        pace.acked(1)
        assertEquals(ms(150), pace.roomBytes())
        assertEquals(150, pace.inFlightMs)
    }

    @Test
    fun waitingAudioBeyondTheLimitIsTheDelayToDrop() {
        val pace = AudioPacing(bytesPerMs)
        assertEquals(ms(AudioPacing.BASE_MS + AudioPacing.MARGIN_MS), pace.latencyLimitBytes())
    }

    @Test
    fun aNewStreamAndStrayAcksStartFromNothing() {
        val pace = AudioPacing(bytesPerMs)
        pace.sent(ms(100))
        pace.reset()
        pace.acked(3)
        assertEquals(0, pace.inFlightBytes)
        pace.sent(ms(20))
        pace.acked(2)
        assertEquals(0, pace.inFlightBytes)
    }

    @Test
    fun aCarThatNeedsMoreGetsItStepByStepThenCalmTakesItBack() {
        val pace = AudioPacing(bytesPerMs)
        assertTrue(pace.loosen(1_000))
        assertEquals(AudioPacing.BASE_MS + AudioPacing.STEP_MS, pace.allowanceMs)
        // Not again right away: one hiccup is one step
        assertFalse(pace.loosen(1_500))
        var now = 1_500L
        repeat(20) {
            now += AudioPacing.LOOSEN_GAP_MS
            pace.loosen(now)
        }
        assertEquals(AudioPacing.MAX_MS, pace.allowanceMs)

        assertFalse(pace.tighten(now + AudioPacing.CALM_MS - 1))
        now += AudioPacing.CALM_MS
        assertTrue(pace.tighten(now))
        assertEquals(AudioPacing.MAX_MS - AudioPacing.STEP_MS, pace.allowanceMs)
        repeat(20) {
            now += AudioPacing.CALM_MS
            pace.tighten(now)
        }
        assertEquals(AudioPacing.BASE_MS, pace.allowanceMs)
        assertFalse(pace.tighten(now + AudioPacing.CALM_MS))
    }

    @Test
    fun aStepBackUndoneAtOnceWaitsLongerNextTime() {
        val pace = AudioPacing(bytesPerMs)
        var now = 0L
        pace.loosen(now)
        now += AudioPacing.LOOSEN_GAP_MS
        pace.loosen(now)
        assertEquals(AudioPacing.BASE_MS + 2 * AudioPacing.STEP_MS, pace.allowanceMs)

        // Calm, a step back, and trouble right after it: twice the calm before the next try
        now += AudioPacing.CALM_MS
        assertTrue(pace.tighten(now))
        now += 5_000
        assertTrue(pace.loosen(now))
        assertEquals(2 * AudioPacing.CALM_MS, pace.calmMs)
        assertFalse(pace.tighten(now + AudioPacing.CALM_MS))
        // More trouble in the same spell doesn't double it again
        pace.loosen(now + 1_000)
        assertEquals(2 * AudioPacing.CALM_MS, pace.calmMs)

        // It keeps growing while every step back is undone, up to the most
        repeat(10) {
            now += pace.calmMs + 1_000
            assertTrue(pace.tighten(now))
            pace.loosen(now + 1_000)
            now += 1_000
        }
        assertEquals(AudioPacing.MAX_CALM_MS, pace.calmMs)

        // A step back that holds changes nothing
        now += pace.calmMs + 1_000
        assertTrue(pace.tighten(now))
        pace.loosen(now + AudioPacing.CALM_MS + 1)
        assertEquals(AudioPacing.MAX_CALM_MS, pace.calmMs)
    }

    @Test
    fun overANetworkAStallOfASecondWaitsInsteadOfBeingDropped() {
        val cable = AudioPacing(bytesPerMs)
        val network = AudioPacing(bytesPerMs, AudioPacing.Limits.NETWORK)
        // The allowance on its way and no ack for a second: a second captured meanwhile waits on the phone
        for (pace in listOf(cable, network)) pace.sent(ms(AudioPacing.BASE_MS))
        val waiting = ms(1000)
        assertTrue(cable.inFlightBytes + waiting > cable.latencyLimitBytes())
        assertTrue(network.inFlightBytes + waiting <= network.latencyLimitBytes())
        // Same small delay on a steady link
        assertEquals(cable.roomBytes(), network.roomBytes())
    }

    @Test
    fun overANetworkTheAllowanceGrowsFurtherAndFaster() {
        val pace = AudioPacing(bytesPerMs, AudioPacing.Limits.NETWORK)
        assertTrue(pace.loosen(0))
        assertEquals(AudioPacing.BASE_MS + AudioPacing.NETWORK_STEP_MS, pace.allowanceMs)
        var now = 0L
        repeat(20) {
            now += AudioPacing.LOOSEN_GAP_MS
            pace.loosen(now)
        }
        assertEquals(AudioPacing.NETWORK_MAX_MS, pace.allowanceMs)
    }

    @Test
    fun underAPictureTheNetworkDelayGoesBackToTheCables() {
        val pace = AudioPacing(bytesPerMs, AudioPacing.Limits.NETWORK)
        var now = 0L
        repeat(20) {
            now += AudioPacing.LOOSEN_GAP_MS
            pace.loosen(now)
        }
        assertEquals(AudioPacing.NETWORK_MAX_MS, pace.allowanceMs)

        assertTrue(pace.use(AudioPacing.Limits.CABLE))
        assertFalse(pace.use(AudioPacing.Limits.CABLE))
        assertEquals(AudioPacing.MAX_MS, pace.allowanceMs)
        assertEquals(ms(AudioPacing.MAX_MS + AudioPacing.MARGIN_MS), pace.latencyLimitBytes())
        // Back to music: the network's margin again, the allowance grows from where it is
        assertTrue(pace.use(AudioPacing.Limits.NETWORK))
        assertEquals(ms(AudioPacing.MAX_MS + AudioPacing.NETWORK_MARGIN_MS), pace.latencyLimitBytes())
    }
}
