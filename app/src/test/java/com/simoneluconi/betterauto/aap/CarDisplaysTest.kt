package com.simoneluconi.betterauto.aap

import aap_protobuf.service.media.sink.message.DisplayTypeOuterClass.DisplayType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarDisplaysTest {
    private val main = VideoSink(channelId = 3, displayId = 0, type = DisplayType.DISPLAY_TYPE_MAIN)
    private val untyped = VideoSink(channelId = 3, displayId = 0, type = null)
    private val cluster = VideoSink(channelId = 64, displayId = 1, type = DisplayType.DISPLAY_TYPE_CLUSTER)
    private val auxiliary = VideoSink(channelId = 70, displayId = 2, type = DisplayType.DISPLAY_TYPE_AUXILIARY)

    @Test
    fun theMainScreenIsFoundWhereverTheCarListsIt() {
        // The Desktop Head Unit 2.1 lists its cluster first
        assertEquals(main, CarDisplays.main(listOf(cluster, main)))
        assertEquals(untyped, CarDisplays.main(listOf(cluster, untyped)))
        assertNull(CarDisplays.main(listOf(cluster)))
    }

    @Test
    fun theClusterIsTheClusterSinkElseAnAuxiliaryOne() {
        assertEquals(cluster, CarDisplays.cluster(listOf(cluster, main, auxiliary)))
        assertEquals(cluster, CarDisplays.cluster(listOf(main, auxiliary, cluster)))
        assertEquals(auxiliary, CarDisplays.cluster(listOf(main, auxiliary)))
        assertNull(CarDisplays.cluster(listOf(main)))
        assertNull(CarDisplays.cluster(listOf(untyped)))
    }

    @Test
    fun theSettingOffLeavesTheClusterOut() {
        assertNull(CarDisplays.cluster(listOf(main, cluster), enabled = false))
    }

    @Test
    fun aSecondMainScreenIsNeverTheCluster() {
        val secondMain = VideoSink(channelId = 9, displayId = 5, type = DisplayType.DISPLAY_TYPE_MAIN)
        assertNull(CarDisplays.cluster(listOf(main, secondMain)))
    }

    @Test
    fun inputsGoToTheScreenOfTheirDisplay() {
        assertEquals(InputTarget.MAIN, CarDisplays.inputTarget(null, main, cluster))
        assertEquals(InputTarget.MAIN, CarDisplays.inputTarget(0, main, cluster))
        assertEquals(InputTarget.CLUSTER, CarDisplays.inputTarget(1, main, cluster))
        // Another display's, or the cluster's while it is not drawn: left closed
        assertEquals(InputTarget.NONE, CarDisplays.inputTarget(2, main, cluster))
        assertEquals(InputTarget.NONE, CarDisplays.inputTarget(1, main, null))
        // No main sink found: display 0 is taken as the main one, as before
        assertEquals(InputTarget.MAIN, CarDisplays.inputTarget(0, null, cluster))
    }
}
