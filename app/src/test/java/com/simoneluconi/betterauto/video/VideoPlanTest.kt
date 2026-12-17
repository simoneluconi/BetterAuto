package com.simoneluconi.betterauto.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoPlanTest {
    private val p480 = VideoOffer(0, 800, 480, 30)
    private val p720 = VideoOffer(1, 1280, 720, 60)
    private val p1080 = VideoOffer(2, 1920, 1080, 60)
    private val p1440 = VideoOffer(3, 2560, 1440, 60)
    private val all = listOf(p480, p720, p1080, p1440)

    private fun plan(offers: List<VideoOffer>, quality: VideoQuality = VideoQuality.STANDARD, wireless: Boolean = false, accepted: List<Int> = emptyList()) =
        VideoPlanner.plan(offers, accepted, quality, wireless)!!

    @Test
    fun theBiggestWithinTheQualityIsChosen() {
        assertEquals(2, plan(all).index)
        assertEquals(1, plan(all, VideoQuality.LIGHT).index)
        assertEquals(3, plan(all, VideoQuality.HIGH).index)
    }

    @Test
    fun onlyWhatTheCarAcceptsIsChosenFrom() {
        assertEquals(1, plan(all, accepted = listOf(0, 1)).index)
        // An index the car lists but never offered is left out; nothing left means no plan
        assertEquals(0, plan(all, accepted = listOf(0, 9)).index)
        assertNull(VideoPlanner.plan(all, listOf(9), VideoQuality.STANDARD, false))
        assertNull(VideoPlanner.plan(emptyList(), emptyList(), VideoQuality.STANDARD, false))
    }

    @Test
    fun nothingWithinTheQualityTakesTheSmallest() {
        assertEquals(2, plan(listOf(p1080, p1440), VideoQuality.LIGHT).index)
        // One offer only: that one, whatever the quality
        assertEquals(3, plan(listOf(p1440)).index)
    }

    @Test
    fun aSizeOfAnotherShapeIsLeftOut() {
        // 1280x720 frame of which a 1280x480 strip is shown, and an 800x480 of another shape (wanted by Light)
        val wide = VideoOffer(0, 1280, 720, 30, 1280, 480)
        val other = VideoOffer(1, 800, 480, 30)
        assertEquals(0, plan(listOf(wide, other), VideoQuality.LIGHT).index)
        // The same shape within 5% stays in
        val close = VideoOffer(2, 800, 480, 30, 780, 300)
        assertEquals(2, plan(listOf(VideoOffer(0, 1920, 1080, 30, 1920, 720), close), VideoQuality.LIGHT).index)
    }

    @Test
    fun theFrameRateFollowsTheQualityAndTheLink() {
        assertEquals(60, plan(listOf(p720)).fps)
        assertEquals(30, plan(listOf(p720), wireless = true).fps)
        assertEquals(30, plan(listOf(p720), VideoQuality.LIGHT).fps)
        assertEquals(60, plan(listOf(p720), VideoQuality.HIGH, wireless = true).fps)
        // Never above what the configuration says
        assertEquals(30, plan(listOf(p480), VideoQuality.HIGH).fps)
    }

    @Test
    fun ofTwoOfTheSameSizeTheWantedFrameRateWins() {
        val at30 = VideoOffer(0, 1280, 720, 30)
        val at60 = VideoOffer(1, 1280, 720, 60)
        assertEquals(1, plan(listOf(at30, at60)).index)
        assertEquals(0, plan(listOf(at60, at30), wireless = true).index)
    }

    @Test
    fun theBitrateHasCeilingsBySizeAndOverWiFi() {
        // An eighth of a bit per pixel and frame below the ceilings
        assertEquals(1280 * 720 * 60 / 8, VideoPlanner.bitrate(1280, 720, 60, VideoQuality.STANDARD, false))
        assertEquals(12_000_000, VideoPlanner.bitrate(1920, 1080, 60, VideoQuality.STANDARD, false))
        assertEquals(1920 * 1080 * 30 / 8, VideoPlanner.bitrate(1920, 1080, 30, VideoQuality.STANDARD, true))
        assertEquals(8_000_000, VideoPlanner.bitrate(1920, 1080, 60, VideoQuality.STANDARD, true))
        assertEquals(12_000_000, VideoPlanner.bitrate(1920, 1080, 60, VideoQuality.HIGH, true))
        assertEquals(24_000_000, VideoPlanner.bitrate(3840, 2160, 60, VideoQuality.HIGH, false))
        // Light: 60%, with a floor for small screens
        assertEquals((1280 * 720 * 30 / 8 * 0.6).toInt(), VideoPlanner.bitrate(1280, 720, 30, VideoQuality.LIGHT, false))
        assertEquals(1_500_000, VideoPlanner.bitrate(800, 480, 30, VideoQuality.LIGHT, false))
    }
}
