package com.simoneluconi.betterauto.transport.wireless

import aap_protobuf.aaw.MessageIdOuterClass.MessageId
import aap_protobuf.aaw.StatusOuterClass.Status
import aap_protobuf.aaw.WifiConnectionStatusOuterClass.WifiConnectionStatus
import aap_protobuf.aaw.WifiInfoRequestOuterClass.WifiInfoRequest
import aap_protobuf.aaw.WifiInfoResponseOuterClass.WifiInfoResponse
import aap_protobuf.aaw.WifiPingOuterClass.WifiPing
import aap_protobuf.aaw.WifiStartRequestOuterClass.WifiStartRequest
import aap_protobuf.aaw.WifiStartResponseOuterClass.WifiStartResponse
import aap_protobuf.aaw.WifiVersionRequestOuterClass.WifiVersionRequest
import aap_protobuf.aaw.WifiVersionResponseOuterClass.WifiVersionResponse
import aap_protobuf.aaw.WifiVersionResponseOuterClass.WppWifiDeviceInfo
import aap_protobuf.aaw.WifiSecurityModeOuterClass.WifiSecurityMode
import com.google.protobuf.MessageLite
import com.simoneluconi.betterauto.EventLog
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** What the head unit (or dongle) tells the phone over Bluetooth: its WiFi, and where its AAP server listens. */
data class WifiEndpoint(
    val ssid: String,
    val password: String,
    val bssid: String,
    val security: WifiSecurityMode,
    val host: String,
    val port: Int,
)

/**
 * The phone side of the wireless Android Auto bootstrap, over the Bluetooth RFCOMM channel the head unit
 * (or dongle) offers. Frames are `[u16 length][u16 message id][protobuf]`, big-endian, the length
 * counting the protobuf only. The head unit leads:
 *
 *   HU -> WifiVersionRequest (newer units only)   phone -> WifiVersionResponse (with the phone's id)
 *   HU -> WifiStartRequest (its IP and port)      phone -> WifiInfoRequest, WifiStartResponse
 *   HU -> WifiInfoResponse (SSID, password, ...)
 *   (the phone joins the WiFi and opens TCP)      phone -> WifiConnectionStatus
 *
 * The order and the fields are the official app's (seen in a Bluetooth capture with a Bytelink dongle).
 * [deviceSerial] identifies the phone to the head unit: the official app sends the phone's hardware serial, which
 * an app can't read, so a stable id of our own stands in for it.
 *
 * A head unit stating version 2 or later (cars on Google's receiver library state 4.x) gets more, as AARE and
 * open-headunit describe the official app: [deviceId] in the version response (without it every other phone
 * message is dropped), a ping every second for as long as the Bluetooth link is up (it hangs up after 10 s
 * without one), its own pings answered, and, should it not ask to start within [startAfterMs], the phone asks
 * (a WifiStartRequest of its own, answered by a WifiStartResponse with the address). Version 1 units and those
 * stating none keep the exchange above, which they were seen to work with.
 */
class WirelessBootstrap(
    input: InputStream,
    output: OutputStream,
    private val deviceSerial: String,
    private val deviceId: String = deviceSerial,
    private val pingEveryMs: Long = PING_EVERY_MS,
    private val startAfterMs: Long = START_AFTER_MS,
) {
    private val input = DataInputStream(input)
    private val output = DataOutputStream(output)

    @Volatile
    private var stopped = false
    @Volatile
    private var host: String? = null
    @Volatile
    private var startAsked = false
    private val helpers = ArrayList<Thread>()

    /** Runs the exchange up to the credentials; blocks until they arrive or the stream breaks. */
    fun negotiate(): WifiEndpoint {
        var port = 0
        var modern = false
        try {
            while (true) {
                val length = input.readUnsignedShort()
                val id = input.readUnsignedShort()
                val payload = ByteArray(length).also { input.readFully(it) }
                when (id) {
                    MessageId.WIFI_VERSION_REQUEST_VALUE -> {
                        // It waits for the answer before anything else: agree on its own version. A Bytelink dongle
                        // said nothing more until the answer carried the phone's id, as the official app's does
                        val request = WifiVersionRequest.parseFrom(payload)
                        val major = if (request.hasMajorVersion()) request.majorVersion else 1
                        val minor = if (request.hasMinorVersion()) request.minorVersion else 0
                        modern = major >= 2
                        EventLog.log("Wireless: head unit bootstrap version $major.$minor${describe(request)}")
                        val response = WifiVersionResponse.newBuilder().setMajorVersion(major).setMinorVersion(minor)
                            .setDeviceSerial(deviceSerial).setStatus(Status.STATUS_SUCCESS)
                        if (modern) response.setDeviceInfo(WppWifiDeviceInfo.newBuilder().setDeviceId(deviceId))
                        send(MessageId.WIFI_VERSION_RESPONSE_VALUE, response.build())
                        if (modern) {
                            EventLog.log("Wireless: pinging the head unit every second, as its version asks")
                            helper(::pingLoop)
                            helper(::startIfNotAsked)
                        }
                    }
                    MessageId.WIFI_START_REQUEST_VALUE -> {
                        startAsked = true
                        val request = WifiStartRequest.parseFrom(payload)
                        host = request.ipAddress
                        port = request.port
                        EventLog.log("Wireless: head unit at ${request.ipAddress}:$port, asking for its WiFi")
                        send(MessageId.WIFI_INFO_REQUEST_VALUE, WifiInfoRequest.getDefaultInstance())
                        // Right away and with the status only, as the official app does
                        send(MessageId.WIFI_START_RESPONSE_VALUE, WifiStartResponse.newBuilder().setStatus(Status.STATUS_SUCCESS).build())
                    }
                    MessageId.WIFI_START_RESPONSE_VALUE -> {
                        // The answer to the phone's own start request
                        val response = WifiStartResponse.parseFrom(payload)
                        when {
                            host != null -> Unit
                            response.status != Status.STATUS_SUCCESS ->
                                EventLog.log("Wireless: the head unit can't start yet (${response.status}), asking again")
                            else -> {
                                host = response.ipAddress
                                port = response.port
                                EventLog.log("Wireless: head unit at ${response.ipAddress}:$port, asking for its WiFi")
                                send(MessageId.WIFI_INFO_REQUEST_VALUE, WifiInfoRequest.getDefaultInstance())
                            }
                        }
                    }
                    MessageId.WIFI_INFO_RESPONSE_VALUE -> {
                        val info = try {
                            WifiInfoResponse.parseFrom(payload)
                        } catch (e: IOException) {
                            throw IOException("WiFi details unreadable (${shape(payload)}): ${e.message}", e)
                        }
                        val address = host ?: throw IOException("WiFi credentials arrived before the head unit's address")
                        if (info.ssid.isEmpty()) throw IOException("WiFi details without a network name (${shape(payload)})")
                        val security = if (info.hasSecurityMode()) "${info.securityMode}" else "security not stated or unknown (${shape(payload)})"
                        EventLog.log("Wireless: WiFi \"${info.ssid}\" (${info.bssid}), $security, password ${describePassword(info.password)}")
                        // Its pings keep coming while the link is up: answered for the whole session
                        if (modern) helper(::listen)
                        return WifiEndpoint(info.ssid, info.password, info.bssid, info.securityMode, address, port)
                    }
                    else -> other(id, payload)
                }
            }
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    /** After the WiFi join and the TCP connection: tells the head unit how it went. */
    fun reportConnection(status: Status) {
        send(MessageId.WIFI_CONNECTION_STATUS_VALUE, WifiConnectionStatus.newBuilder().setStatus(status).build())
    }

    /** Ends the pings and the listening, with the Bluetooth link. */
    fun stop() {
        stopped = true
        synchronized(helpers) { helpers.forEach(Thread::interrupt) }
    }

    /** A message outside the exchange: pings answered, the rest logged. */
    private fun other(id: Int, payload: ByteArray) {
        when (id) {
            MessageId.WIFI_PING_REQUEST_VALUE -> send(MessageId.WIFI_PING_RESPONSE_VALUE, payload)
            MessageId.WIFI_PING_RESPONSE_VALUE -> Unit
            // It may carry the WiFi password: never its bytes
            MessageId.WIFI_SETUP_INFO_VALUE -> EventLog.log("Wireless: setup info ignored (${payload.size} bytes)")
            // The bytes too, so a head unit that talks differently shows in the log (never the credentials above)
            else -> EventLog.log("Wireless: message ${MessageId.forNumber(id) ?: id} ignored [${payload.take(64).toByteArray().hex()}]")
        }
    }

    private fun pingLoop() {
        while (!stopped) {
            Thread.sleep(pingEveryMs)
            send(MessageId.WIFI_PING_REQUEST_VALUE, WifiPing.newBuilder().setTimestampMs(System.currentTimeMillis()).build())
        }
    }

    /** The official app asks the head unit to start when it hasn't within 5 s, and again every 2 s while it can't. */
    private fun startIfNotAsked() {
        Thread.sleep(startAfterMs)
        var first = true
        while (!stopped && !startAsked && host == null) {
            if (first) EventLog.log("Wireless: the head unit didn't ask to start, asking it")
            first = false
            send(MessageId.WIFI_START_REQUEST_VALUE, ByteArray(0))
            Thread.sleep(START_AGAIN_MS)
        }
    }

    /** Reads on after the exchange, so the head unit's pings are answered and nothing piles up unread. */
    private fun listen() {
        while (!stopped) {
            val length = input.readUnsignedShort()
            val id = input.readUnsignedShort()
            other(id, ByteArray(length).also { input.readFully(it) })
        }
    }

    /** Runs [block] on a daemon thread until [stop] or until the link breaks. */
    private fun helper(block: () -> Unit) {
        val thread = Thread {
            try {
                block()
            } catch (_: InterruptedException) {
            } catch (_: IOException) {
            }
        }.apply { isDaemon = true }
        synchronized(helpers) { helpers += thread }
        thread.start()
    }

    private fun send(id: Int, message: MessageLite) = send(id, message.toByteArray())

    private fun send(id: Int, bytes: ByteArray) {
        synchronized(output) {
            output.writeShort(bytes.size)
            output.writeShort(id)
            output.write(bytes)
            output.flush()
        }
    }

    private fun ByteArray.hex() = joinToString(" ") { "%02x".format(it) }

    companion object {
        private const val PING_EVERY_MS = 1_000L
        private const val START_AFTER_MS = 5_000L
        private const val START_AGAIN_MS = 2_000L

        /** A new id for [deviceSerial]: 14 capitals and digits, the shape of a phone's serial. */
        fun newDeviceSerial(random: java.util.Random = java.security.SecureRandom()): String {
            val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789"
            return String(CharArray(14) { chars[random.nextInt(chars.length)] })
        }

        /**
         * A message's fields for the log without what they hold: numbers as they are, text and bytes as their
         * length only (they may be a password). "1:str(12) 4=40" = field 1, 12 bytes; field 4, the number 40.
         */
        internal fun shape(payload: ByteArray): String {
            val parts = ArrayList<String>()
            var i = 0
            fun varint(): Long {
                var result = 0L
                var shift = 0
                while (true) {
                    val b = payload[i++].toInt() and 0xff
                    result = result or ((b and 0x7f).toLong() shl shift)
                    if (b < 0x80) return result
                    shift += 7
                }
            }
            try {
                while (i < payload.size) {
                    val key = varint()
                    val field = key ushr 3
                    when ((key and 7).toInt()) {
                        0 -> parts += "$field=${varint()}"
                        2 -> varint().toInt().let { parts += "$field:str($it)"; i += it }
                        5 -> { parts += "$field:fixed32"; i += 4 }
                        1 -> { parts += "$field:fixed64"; i += 8 }
                        else -> { parts += "?"; break }
                    }
                }
            } catch (_: IndexOutOfBoundsException) {
                parts += "cut short"
            }
            return parts.joinToString(" ").ifEmpty { "empty" }
        }

        /**
         * A WiFi password's shape for the log, never its characters: Android refuses a WPA2 one outside 8-63
         * characters (or 64 hex digits) at once. "12 characters", "64 characters, all hex", "none".
         */
        internal fun describePassword(password: String): String = when {
            password.isEmpty() -> "none"
            else -> buildString {
                append("${password.length} characters")
                if (password.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) append(", all hex")
                if (password.any { it.code !in 0x20..0x7e }) append(", not plain ASCII")
            }
        }

        /** What a version request says about the car, for the log (never the vehicle's id). */
        internal fun describe(request: WifiVersionRequest): String {
            val parts = ArrayList<String>()
            if (!request.hasMajorVersion() && !request.hasMinorVersion()) parts += "none stated"
            if (request.hasCarInfo()) {
                val car = request.carInfo
                listOf(car.make, car.model, car.year).filter(String::isNotBlank).joinToString(" ").takeIf(String::isNotEmpty)?.let(parts::add)
                listOf(car.headUnitMake, car.headUnitModel, car.headUnitSoftwareVersion).filter(String::isNotBlank)
                    .joinToString(", ").takeIf(String::isNotEmpty)?.let { parts += "head unit $it" }
            }
            if (request.supportedWifiChannelsCount > 0) {
                parts += "WiFi ${request.supportedWifiChannelsList.joinToString("/")} MHz"
            }
            if (request.hasWppInfo()) parts += "bootstrap over TCP at ${request.wppInfo.ipAddress}:${request.wppInfo.port}"
            return if (parts.isEmpty()) "" else " (${parts.joinToString("; ")})"
        }
    }
}
