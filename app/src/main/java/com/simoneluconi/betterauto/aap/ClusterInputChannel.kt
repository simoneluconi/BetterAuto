package com.simoneluconi.betterauto.aap

import aap_protobuf.service.inputsource.InputMessageIdOuterClass.InputMessageId
import aap_protobuf.service.inputsource.message.InputReportOuterClass.InputReport
import aap_protobuf.service.media.sink.message.KeyBindingRequestOuterClass.KeyBindingRequest
import aap_protobuf.service.media.sink.message.KeyBindingResponseOuterClass.KeyBindingResponse
import com.simoneluconi.betterauto.EventLog

/**
 * The input endpoint of the instrument cluster's screen (its own display id), opened beside the cluster's video.
 * The cluster's first screen has nothing to press yet: the car's keys there are bound and logged only, to learn
 * what a car sends.
 */
class ClusterInputChannel(
    session: AapSession,
    channelId: Int,
    private val keycodes: List<Int>,
) : ServiceChannel(session, channelId) {
    override val name = "cluster input"

    private var logged = 0

    override fun onOpened() {
        if (keycodes.isEmpty()) return
        send(
            InputMessageId.INPUT_MESSAGE_KEY_BINDING_REQUEST_VALUE,
            KeyBindingRequest.newBuilder().addAllKeycodes(keycodes).build(),
        )
    }

    override fun onChannelMessage(msg: AapMessage) {
        when (msg.id) {
            InputMessageId.INPUT_MESSAGE_INPUT_REPORT_VALUE -> onReport(InputReport.parseFrom(msg.payload))
            InputMessageId.INPUT_MESSAGE_KEY_BINDING_RESPONSE_VALUE ->
                EventLog.log("Cluster input: key binding status ${KeyBindingResponse.parseFrom(msg.payload).status}")
            else -> EventLog.log("Cluster input: unhandled message ${msg.id} (${msg.payload.size} bytes)")
        }
    }

    private fun onReport(report: InputReport) {
        if (logged >= MAX_LOGGED) return
        logged++
        val parts = buildList {
            if (report.hasKeyEvent()) report.keyEvent.keysList.forEach {
                add("key ${it.keycode} ${if (it.down) "down" else "up"}${if (it.longpress) " (long press)" else ""}")
            }
            if (report.hasRelativeEvent()) report.relativeEvent.dataList.forEach { add("relative ${it.keycode} delta ${it.delta}") }
            if (report.hasTouchEvent()) add("touch ${report.touchEvent.action.name}")
            if (report.hasTouchpadEvent()) add("touchpad ${report.touchpadEvent.action.name}")
            if (report.hasAbsoluteEvent()) add("absolute " + report.absoluteEvent.dataList.joinToString { "${it.keycode}=${it.value}" })
        }
        EventLog.log("Cluster input: ${parts.joinToString().ifEmpty { "empty report" }} (not handled)")
    }

    private companion object {
        /** Enough to learn what a car sends, not a flood for a whole drive. */
        const val MAX_LOGGED = 100
    }
}
