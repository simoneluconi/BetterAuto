package com.simoneluconi.betterauto.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterVideoPlanTest {
    /** A Virtual Cockpit through a head unit mod: 1080p at 30, a 1440x455 part shown. */
    private val cockpit = VideoOffer(0, 1920, 1080, 30, 1440, 455)
    /** The Desktop Head Unit's cluster and a small VW one. */
    private val small = VideoOffer(1, 800, 480, 30, 400, 400)
    private val fast = VideoOffer(2, 1280, 720, 60)

    @Test
    fun theFrameRateIsCappedForTheCluster() {
        val plan = ClusterVideoPlan.plan(listOf(cockpit), emptyList(), wireless = false)!!
        assertEquals(0, plan.index)
        assertEquals(ClusterVideoPlan.MAX_FPS, plan.fps)
        assertEquals(15, plan.fps)
        assertEquals(15, ClusterVideoPlan.plan(listOf(fast), emptyList(), wireless = false)!!.fps)
    }

    @Test
    fun theBitrateIsStandardsAtThatRateForSharpText() {
        val plan = ClusterVideoPlan.plan(listOf(cockpit), emptyList(), wireless = false)!!
        assertEquals(VideoPlanner.bitrate(1920, 1080, 15, VideoQuality.STANDARD, false), plan.bitrate)
        assertTrue(plan.bitrate > VideoPlanner.bitrate(1920, 1080, 15, VideoQuality.LIGHT, false))
        // Still well below what the main screen gets at 1080p 60
        assertTrue(plan.bitrate < VideoPlanner.bitrate(1920, 1080, 60, VideoQuality.STANDARD, false) / 2)
        // Over WiFi the same, under the link's ceiling
        assertEquals(plan.bitrate, ClusterVideoPlan.plan(listOf(cockpit), emptyList(), wireless = true)!!.bitrate)
        // A small cluster gets the floor
        assertEquals(ClusterVideoPlan.MIN_BITRATE, ClusterVideoPlan.plan(listOf(small), emptyList(), wireless = true)!!.bitrate)
    }

    @Test
    fun theSmallestAcceptedOfferIsChosen() {
        assertEquals(1, ClusterVideoPlan.plan(listOf(cockpit, small, fast), emptyList(), false)!!.index)
        assertEquals(2, ClusterVideoPlan.plan(listOf(cockpit, small, fast), listOf(0, 2), false)!!.index)
        assertEquals(0, ClusterVideoPlan.plan(listOf(cockpit, small), listOf(0), false)!!.index)
    }

    @Test
    fun nothingAcceptedMeansNoPlan() {
        assertNull(ClusterVideoPlan.plan(listOf(cockpit), listOf(5), false))
        assertNull(ClusterVideoPlan.plan(emptyList(), emptyList(), false))
    }
}
