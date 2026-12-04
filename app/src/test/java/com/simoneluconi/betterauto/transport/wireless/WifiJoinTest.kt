package com.simoneluconi.betterauto.transport.wireless

import aap_protobuf.aaw.WifiSecurityModeOuterClass.WifiSecurityMode
import com.simoneluconi.betterauto.transport.wireless.WifiJoin.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which ways the phone asks for a head unit's WiFi, by its security and the phone's WPA3. */
class WifiJoinTest {
    @Test
    fun wpa2Wpa3TriesWpa2ThenWpa3() {
        assertEquals(listOf(Way.WPA2, Way.WPA3), WifiJoin.ways(WifiSecurityMode.WPA2_WPA3_PERSONAL, wpa3 = true))
        assertEquals(listOf(Way.WPA2), WifiJoin.ways(WifiSecurityMode.WPA2_WPA3_PERSONAL, wpa3 = false))
    }

    @Test
    fun wpa3OnlyNeedsAPhoneWithWpa3() {
        assertEquals(listOf(Way.WPA3), WifiJoin.ways(WifiSecurityMode.WPA3_PERSONAL, wpa3 = true))
        assertNull(WifiJoin.ways(WifiSecurityMode.WPA3_PERSONAL, wpa3 = false))
    }

    @Test
    fun theOthers() {
        assertEquals(listOf(Way.WPA2), WifiJoin.ways(WifiSecurityMode.WPA2_PERSONAL, wpa3 = true))
        assertEquals(listOf(Way.OPEN), WifiJoin.ways(WifiSecurityMode.OPEN, wpa3 = true))
        assertEquals(listOf(Way.WPA2, Way.WPA3), WifiJoin.ways(WifiSecurityMode.UNKNOWN_SECURITY_MODE, wpa3 = true))
        assertNull(WifiJoin.ways(WifiSecurityMode.WPA2_ENTERPRISE, wpa3 = true))
    }
}
