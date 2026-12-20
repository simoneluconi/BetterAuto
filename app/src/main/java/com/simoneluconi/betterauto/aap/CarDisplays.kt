package com.simoneluconi.betterauto.aap

import aap_protobuf.service.media.sink.message.DisplayTypeOuterClass.DisplayType

/** A video sink the car offers, as the choice of screens sees it; [type] null when the car does not say. */
data class VideoSink(val channelId: Int, val displayId: Int, val type: DisplayType?)

/** Which screen an input endpoint drives. */
enum class InputTarget { MAIN, CLUSTER, NONE }

/**
 * Which of the car's video sinks BetterAuto feeds: the main screen (the launcher), and the instrument cluster when
 * the car offers one. A head unit may list them in any order (the Desktop Head Unit 2.1 lists its cluster first).
 * Pure, tested on the JVM.
 */
object CarDisplays {
    /** The main screen: the first sink typed MAIN, or not typed at all (older head units). */
    fun main(sinks: List<VideoSink>): VideoSink? =
        sinks.firstOrNull { it.type == null || it.type == DisplayType.DISPLAY_TYPE_MAIN }

    /**
     * The instrument cluster's screen: the first CLUSTER sink, else the first AUXILIARY one (head unit mods for the
     * Virtual Cockpit may announce theirs either way). Null when there is none, or [enabled] is off.
     */
    fun cluster(sinks: List<VideoSink>, enabled: Boolean = true): VideoSink? {
        if (!enabled) return null
        val main = main(sinks)
        val others = sinks.filter { it != main && it.type != null && it.type != DisplayType.DISPLAY_TYPE_MAIN }
        return others.firstOrNull { it.type == DisplayType.DISPLAY_TYPE_CLUSTER }
            ?: others.firstOrNull { it.type == DisplayType.DISPLAY_TYPE_AUXILIARY }
    }

    /**
     * The screen an input endpoint belongs to, by its [displayId] (null: not given, the main one): the main
     * screen's, the cluster's when one is fed and has a display of its own, otherwise none (left closed).
     */
    fun inputTarget(displayId: Int?, main: VideoSink?, cluster: VideoSink?): InputTarget {
        val mainDisplay = main?.displayId ?: 0
        return when {
            displayId == null || displayId == mainDisplay -> InputTarget.MAIN
            cluster != null && cluster.displayId == displayId -> InputTarget.CLUSTER
            else -> InputTarget.NONE
        }
    }
}
