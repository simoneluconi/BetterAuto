package com.simoneluconi.betterauto.transport.wireless

import aap_protobuf.aaw.MessageIdOuterClass.MessageId
import aap_protobuf.aaw.StatusOuterClass.Status
import aap_protobuf.aaw.WifiConnectionStatusOuterClass.WifiConnectionStatus
import aap_protobuf.aaw.WifiInfoResponseOuterClass.WifiInfoResponse
import aap_protobuf.aaw.WifiPingOuterClass.WifiPing
import aap_protobuf.aaw.WifiVersionRequestOuterClass.WppCarInfo
import aap_protobuf.aaw.WifiVersionRequestOuterClass.WppEndpoint
import aap_protobuf.aaw.WifiStartRequestOuterClass.WifiStartRequest
import aap_protobuf.aaw.WifiStartResponseOuterClass.WifiStartResponse
import aap_protobuf.aaw.WifiVersionRequestOuterClass.WifiVersionRequest
import aap_protobuf.aaw.WifiVersionResponseOuterClass.WifiVersionResponse
import aap_protobuf.aaw.WifiSecurityModeOuterClass.WifiSecurityMode
import com.google.protobuf.MessageLite
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream

/** The bootstrap against a scripted dongle: what the phone answers, and what it learns. */
class WirelessBootstrapTest {
    private fun frame(out: DataOutputStream, id: Int, message: MessageLite) {
        val bytes = message.toByteArray()
        out.writeShort(bytes.size)
        out.writeShort(id)
        out.write(bytes)
    }

    /** What the dongle sends, in order, as one stream. */
    private fun dongle(vararg frames: Pair<Int, MessageLite>): ByteArrayInputStream {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out -> frames.forEach { (id, m) -> frame(out, id, m) } }
        return ByteArrayInputStream(buffer.toByteArray())
    }

    /** What the phone sent: (message id, payload) frames. */
    private fun sent(bytes: ByteArray): List<Pair<Int, ByteArray>> {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val frames = ArrayList<Pair<Int, ByteArray>>()
        while (input.available() > 0) {
            val length = input.readUnsignedShort()
            val id = input.readUnsignedShort()
            frames += id to ByteArray(length).also { input.readFully(it) }
        }
        return frames
    }

    private val start = MessageId.WIFI_START_REQUEST_VALUE to
        WifiStartRequest.newBuilder().setIpAddress("192.168.4.1").setPort(5288).build()
    private val info = MessageId.WIFI_INFO_RESPONSE_VALUE to WifiInfoResponse.newBuilder()
        .setSsid("AndroidAuto-1234").setPassword("secret-pass").setBssid("02:11:22:33:44:55")
        .setSecurityMode(WifiSecurityMode.WPA2_PERSONAL).build()

    private val serial = "TESTSERIAL1234"

    @Test
    fun learnsTheWifiAndAnswersInOrder() {
        val phone = ByteArrayOutputStream()
        val bootstrap = WirelessBootstrap(dongle(start, info), phone, serial)
        val endpoint = bootstrap.negotiate()

        assertEquals(WifiEndpoint("AndroidAuto-1234", "secret-pass", "02:11:22:33:44:55", WifiSecurityMode.WPA2_PERSONAL, "192.168.4.1", 5288), endpoint)
        val frames = sent(phone.toByteArray())
        // As the official app: the start response right after the info request, with the status only
        assertEquals(listOf(MessageId.WIFI_INFO_REQUEST_VALUE, MessageId.WIFI_START_RESPONSE_VALUE), frames.map { it.first })
        val response = WifiStartResponse.parseFrom(frames[1].second)
        assertEquals(false, response.hasIpAddress())
        assertEquals(false, response.hasPort())
        assertEquals(Status.STATUS_SUCCESS, response.status)

        bootstrap.reportConnection(Status.STATUS_SUCCESS)
        val last = sent(phone.toByteArray()).last()
        assertEquals(MessageId.WIFI_CONNECTION_STATUS_VALUE, last.first)
        assertEquals(Status.STATUS_SUCCESS, WifiConnectionStatus.parseFrom(last.second).status)
    }

    @Test
    fun unknownMessagesAreSkipped() {
        val ping = 9 to WifiStartRequest.newBuilder().setIpAddress("x").setPort(1).build()
        val endpoint = WirelessBootstrap(dongle(ping, start, info), ByteArrayOutputStream(), serial).negotiate()
        assertEquals("AndroidAuto-1234", endpoint.ssid)
    }

    @Test
    fun aVersionRequestIsAnsweredFirstWithItsVersionAndThePhonesId() {
        // Newer dongles (AAWireless) open with it and wait for the answer
        val version = MessageId.WIFI_VERSION_REQUEST_VALUE to WifiVersionRequest.newBuilder().setMajorVersion(1).setMinorVersion(3).build()
        val phone = ByteArrayOutputStream()
        WirelessBootstrap(dongle(version, start, info), phone, serial).negotiate()

        val frames = sent(phone.toByteArray())
        assertEquals(
            listOf(MessageId.WIFI_VERSION_RESPONSE_VALUE, MessageId.WIFI_INFO_REQUEST_VALUE, MessageId.WIFI_START_RESPONSE_VALUE),
            frames.map { it.first },
        )
        val response = WifiVersionResponse.parseFrom(frames[0].second)
        assertEquals(1, response.majorVersion)
        assertEquals(3, response.minorVersion)
        assertEquals(serial, response.deviceSerial)
        assertEquals(Status.STATUS_SUCCESS, response.status)
        // Version 1 units keep the exchange they were seen to work with
        assertEquals(false, response.hasDeviceInfo())
    }

    /** A Dacia's real request (2025, head unit on Google's receiver library), its vehicle id replaced. */
    private val daciaRequest = WifiVersionRequest.newBuilder().setMajorVersion(4).setMinorVersion(2)
        .setSupportedWifiChannelType(0).addAllSupportedWifiChannels(listOf(5180, 5200, 5220, 5240, 5745, 5765, 5785, 5805))
        .setCarInfo(
            WppCarInfo.newBuilder().setMake("Dacia").setModel("XJI").setYear("2025").setVehicleId("VEHICLE-ID")
                .setHeadUnitMake("LG Electronics").setHeadUnitModel("AIVI2 ACCESS DA [AAR]")
                .setHeadUnitSoftwareVersion("AAR.300727955 (1.5.651711302-release) 0"),
        )
        .setWppInfo(WppEndpoint.newBuilder().setIpAddress("0.0.0.0").setPort(22977))
        .build()

    private val deviceId = "3f2c6a8e-0000-4000-8000-000000000001"

    @Test
    fun aReceiverLibraryHeadUnitGetsThePhonesIdAndItsPingsAnswered() {
        val version = MessageId.WIFI_VERSION_REQUEST_VALUE to daciaRequest
        val ping = MessageId.WIFI_PING_REQUEST_VALUE to WifiPing.newBuilder().setTimestampMs(123).build()
        val phone = ByteArrayOutputStream()
        val bootstrap = WirelessBootstrap(dongle(version, ping, start, info), phone, serial, deviceId, pingEveryMs = 60_000, startAfterMs = 60_000)
        val endpoint = bootstrap.negotiate()
        bootstrap.stop()

        assertEquals("192.168.4.1", endpoint.host)
        val frames = sent(phone.toByteArray())
        assertEquals(
            listOf(
                MessageId.WIFI_VERSION_RESPONSE_VALUE, MessageId.WIFI_PING_RESPONSE_VALUE,
                MessageId.WIFI_INFO_REQUEST_VALUE, MessageId.WIFI_START_RESPONSE_VALUE,
            ),
            frames.map { it.first },
        )
        val response = WifiVersionResponse.parseFrom(frames[0].second)
        assertEquals(4, response.majorVersion)
        assertEquals(2, response.minorVersion)
        assertEquals(deviceId, response.deviceInfo.deviceId)
        assertEquals(123L, WifiPing.parseFrom(frames[1].second).timestampMs)
    }

    @Test
    fun thePhoneAsksToStartWhenTheHeadUnitDoesNot() {
        val toPhone = PipedOutputStream()
        val phoneIn = PipedInputStream(toPhone, 4096)
        val phone = ByteArrayOutputStream()
        val bootstrap = WirelessBootstrap(phoneIn, phone, serial, deviceId, pingEveryMs = 60_000, startAfterMs = 50)
        var endpoint: WifiEndpoint? = null
        val worker = Thread { endpoint = bootstrap.negotiate() }.apply { start() }

        DataOutputStream(toPhone).let { out ->
            frame(out, MessageId.WIFI_VERSION_REQUEST_VALUE, daciaRequest)
            out.flush()
            val deadline = System.currentTimeMillis() + 5_000
            while (sentSafely(phone).none { it.first == MessageId.WIFI_START_REQUEST_VALUE } && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            frame(
                out, MessageId.WIFI_START_RESPONSE_VALUE,
                WifiStartResponse.newBuilder().setIpAddress("192.168.4.1").setPort(5288).setStatus(Status.STATUS_SUCCESS).build(),
            )
            frame(out, info.first, info.second)
            out.flush()
        }
        worker.join(5_000)
        bootstrap.stop()
        toPhone.close()

        assertEquals("192.168.4.1", endpoint?.host)
        assertEquals(5288, endpoint?.port)
        val frames = sent(phone.toByteArray())
        assertEquals(
            listOf(MessageId.WIFI_VERSION_RESPONSE_VALUE, MessageId.WIFI_START_REQUEST_VALUE, MessageId.WIFI_INFO_REQUEST_VALUE),
            frames.map { it.first },
        )
        assertEquals(0, frames[1].second.size)
    }

    /** While the phone may be halfway through a frame. */
    private fun sentSafely(phone: ByteArrayOutputStream) = runCatching { sent(phone.toByteArray()) }.getOrDefault(emptyList())

    /** WiFi details as raw fields: ssid, password, then the security mode as a bare number. */
    private fun rawInfo(security: Int): Pair<Int, MessageLite> {
        val raw = WifiInfoResponse.newBuilder().setSsid("CarWiFi").setPassword("secret-pass").build().toByteArray() +
            byteArrayOf(0x20, security.toByte())
        return MessageId.WIFI_INFO_RESPONSE_VALUE to WifiInfoResponse.parseFrom(raw)
    }

    @Test
    fun wpa2Wpa3IsUnderstood() {
        // A 2025 Dacia's details were dropped whole while the enum lacked it
        val endpoint = WirelessBootstrap(dongle(start, rawInfo(40)), ByteArrayOutputStream(), serial).negotiate()
        assertEquals(WifiSecurityMode.WPA2_WPA3_PERSONAL, endpoint.security)
        assertEquals("CarWiFi", endpoint.ssid)
        assertEquals("", endpoint.bssid)
    }

    @Test
    fun anUnknownSecurityModeStillGivesTheWifi() {
        val endpoint = WirelessBootstrap(dongle(start, rawInfo(64)), ByteArrayOutputStream(), serial).negotiate()
        assertEquals(WifiSecurityMode.UNKNOWN_SECURITY_MODE, endpoint.security)
        assertEquals("secret-pass", endpoint.password)
    }

    @Test
    fun theShapeOfAMessageHidesWhatItHolds() {
        val raw = WifiInfoResponse.newBuilder().setSsid("CarWiFi").setPassword("secret-pass").build().toByteArray() +
            byteArrayOf(0x20, 40)
        assertEquals("1:str(7) 2:str(11) 4=40", WirelessBootstrap.shape(raw))
        // A number that never ends
        assertEquals("1:str(7) cut short", WirelessBootstrap.shape(raw.copyOf(9) + byteArrayOf(0x20, 0x80.toByte())))
    }

    @Test
    fun aPasswordIsDescribedNeverShown() {
        assertEquals("11 characters", WirelessBootstrap.describePassword("secret-pass"))
        assertEquals("64 characters, all hex", WirelessBootstrap.describePassword("ab".repeat(32)))
        assertEquals("none", WirelessBootstrap.describePassword(""))
        assertEquals("9 characters, not plain ASCII", WirelessBootstrap.describePassword("pässword1"))
    }

    @Test
    fun theLogLineSaysTheCarButNotItsId() {
        val line = WirelessBootstrap.describe(daciaRequest)
        assertEquals(true, line.contains("Dacia XJI 2025"))
        assertEquals(true, line.contains("AIVI2 ACCESS DA [AAR]"))
        assertEquals(false, line.contains("VEHICLE-ID"))
    }

    @Test
    fun aBytelinkVersionRequestWithFieldsOfItsOwnIsAnswered() {
        // Its real request: major 1, minor 0, then fields 3 = 0 and 4 = 36 the proto doesn't know
        val raw = byteArrayOf(0x08, 0x01, 0x10, 0x00, 0x18, 0x00, 0x20, 0x24)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            out.writeShort(raw.size)
            out.writeShort(MessageId.WIFI_VERSION_REQUEST_VALUE)
            out.write(raw)
            frame(out, start.first, start.second)
            frame(out, info.first, info.second)
        }
        val phone = ByteArrayOutputStream()
        WirelessBootstrap(ByteArrayInputStream(buffer.toByteArray()), phone, serial).negotiate()

        val response = WifiVersionResponse.parseFrom(sent(phone.toByteArray())[0].second)
        assertEquals(1, response.majorVersion)
        assertEquals(0, response.minorVersion)
        assertEquals(serial, response.deviceSerial)
    }

    @Test
    fun aNewPhoneIdLooksLikeASerial() {
        val id = WirelessBootstrap.newDeviceSerial(java.util.Random(1))
        assertEquals(14, id.length)
        assertEquals(true, id.all { it in 'A'..'Z' || it in '0'..'9' })
    }

    @Test
    fun securityModesAreTheBootstrapsBitFlags() {
        // An AAWireless dongle sends 8 for its WPA2 network; the projection channel's numbering read it as enterprise
        assertEquals(WifiSecurityMode.WPA2_PERSONAL, WifiSecurityMode.forNumber(8))
        assertEquals(WifiSecurityMode.WPA_WPA2_PERSONAL, WifiSecurityMode.forNumber(12))
    }

    @Test(expected = IOException::class)
    fun credentialsWithoutAnAddressAreAnError() {
        WirelessBootstrap(dongle(info), ByteArrayOutputStream(), serial).negotiate()
    }

    @Test(expected = EOFException::class)
    fun aDongleThatHangsUpEndsTheExchange() {
        WirelessBootstrap(dongle(start), ByteArrayOutputStream(), serial).negotiate()
    }
}
