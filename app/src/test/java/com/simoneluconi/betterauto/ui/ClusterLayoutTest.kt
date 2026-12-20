package com.simoneluconi.betterauto.ui

import aap_protobuf.service.media.shared.message.InsetsOuterClass.Insets
import aap_protobuf.service.media.shared.message.UiConfigOuterClass.UiConfig
import aap_protobuf.service.media.sink.message.VideoCodecResolutionTypeOuterClass.VideoCodecResolutionType
import aap_protobuf.service.media.sink.message.VideoConfigurationOuterClass.VideoConfiguration
import com.simoneluconi.betterauto.aap.viewport
import com.simoneluconi.betterauto.car.Edges
import com.simoneluconi.betterauto.car.Viewport
import com.simoneluconi.betterauto.ui.cluster.ClusterArea
import com.simoneluconi.betterauto.ui.cluster.ClusterLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterLayoutTest {

    @Test
    fun theDesktopHeadUnitsClusterDrawsInTheCentredSquare() {
        // DHU 2.1 "-Add cluster": 800x480 with margins 400x80
        val cfg = VideoConfiguration.newBuilder()
            .setCodecResolution(VideoCodecResolutionType.VIDEO_800x480)
            .setWidthMargin(400)
            .setHeightMargin(80)
            .build()
        val area = ClusterLayout.area(cfg.viewport())
        assertEquals(ClusterArea(200, 40, 400, 400), area)
        // 480 dp wide at the least
        assertEquals(400 / ClusterLayout.DESIGN_WIDTH, ClusterLayout.scale(area.width, area.height), 0.001f)
    }

    @Test
    fun aVirtualCockpitDrawsInsideItsMarginsAndInsets() {
        // 1080p with a 1440x455 part shown, and parts of it under the cockpit's own dials
        val ui = UiConfig.newBuilder()
            .setMargins(Insets.newBuilder().setLeft(240).setTop(312).setRight(240).setBottom(313))
            .setContentInsets(Insets.newBuilder().setLeft(127).setTop(40).setRight(127).setBottom(40))
        val cfg = VideoConfiguration.newBuilder()
            .setCodecResolution(VideoCodecResolutionType.VIDEO_1920x1080)
            .setUiConfig(ui)
            .build()
        val area = ClusterLayout.area(cfg.viewport())
        assertEquals(ClusterArea(240 + 127, 312 + 40, 1440 - 254, 455 - 80), area)
        // Wide and short: the height sets the scale, the full design height fits
        val scale = ClusterLayout.scale(area.width, area.height)
        assertEquals(375 / ClusterLayout.DESIGN_HEIGHT, scale, 0.001f)
        assertTrue(area.width / scale >= ClusterLayout.DESIGN_WIDTH)
    }

    @Test
    fun insetsThatLeaveNothingAreIgnored() {
        val viewport = Viewport(800, 480, 0, 0, 800, 480, Edges(400, 0, 400, 0))
        assertEquals(ClusterArea(0, 0, 800, 480), ClusterLayout.area(viewport))
    }

    @Test
    fun aTinyClusterKeepsAReadableScale() {
        assertEquals(0.5f, ClusterLayout.scale(100, 60), 0.001f)
    }
}
