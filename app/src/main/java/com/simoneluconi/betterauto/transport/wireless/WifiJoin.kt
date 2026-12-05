package com.simoneluconi.betterauto.transport.wireless

import aap_protobuf.aaw.WifiSecurityModeOuterClass.WifiSecurityMode
import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.net.ConnectivityManager
import android.net.MacAddress
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.audio.ShizukuAudio
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Joins the head unit's (or dongle's) WiFi for this app only, without internet and without touching the
 * phone's own WiFi settings: Android asks the driver once per network, then remembers. [release] gives
 * the network back; [onLost] is called if it goes away during the session.
 */
class WifiJoin(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val appContext = context.applicationContext
    private val wifiManager = appContext.getSystemService(WifiManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    var onLost: (() -> Unit)? = null

    /** The head unit's WiFi as the phone last measured it ("-62 dBm, 433 Mbps"), null before the first report. */
    @Volatile
    var signal: String? = null
        private set

    /** How the phone asks for the network; a WPA2/WPA3 one may take more than one try. */
    enum class Way { OPEN, WPA2, WPA3 }

    fun join(endpoint: WifiEndpoint, timeoutMs: Long): Network {
        val wpa3 = wifiManager?.isWpa3SaeSupported == true
        val ways = ways(endpoint.security, wpa3)
            ?: throw IOException("WiFi security ${endpoint.security} is not supported" + if (!wpa3) " by this phone" else "")
        val each = timeoutMs / ways.size
        ways.forEachIndexed { index, way ->
            if (index > 0) EventLog.log("Wireless: not joined as ${ways[index - 1]}, trying $way")
            attempt(endpoint, way, each)?.let { return it }
        }
        throw IOException("could not join the WiFi \"${endpoint.ssid}\"" + if (ways.size > 1) " (tried ${ways.joinToString(" and ")})" else "")
    }

    /** One request for the network; null when it doesn't come up in [timeoutMs] (or the driver said no). */
    private fun attempt(endpoint: WifiEndpoint, way: Way, timeoutMs: Long): Network? {
        // Dongles often hide their network: without asking for it by name the phone never finds it
        val specifier = WifiNetworkSpecifier.Builder().setSsid(endpoint.ssid).setIsHiddenSsid(true).apply {
            runCatching { MacAddress.fromString(endpoint.bssid) }.getOrNull()?.let(::setBssid)
            when (way) {
                Way.OPEN -> Unit
                Way.WPA2 -> setWpa2Passphrase(endpoint.password)
                Way.WPA3 -> setWpa3Passphrase(endpoint.password)
            }
        }.build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
        val ready = CountDownLatch(1)
        var network: Network? = null
        val newCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(available: Network) {
                network = available
                ready.countDown()
            }

            override fun onUnavailable() = ready.countDown()

            // Android reports every change of the signal here: kept for the session's minute log
            override fun onCapabilitiesChanged(changed: Network, capabilities: NetworkCapabilities) {
                if (changed != network) return
                (capabilities.transportInfo as? WifiInfo)?.let { signal = "${it.rssi} dBm, ${it.linkSpeed} Mbps" }
            }

            override fun onLost(lost: Network) {
                if (lost == network) {
                    EventLog.log("Wireless: the head unit's WiFi was lost")
                    onLost?.invoke()
                }
            }
        }
        callback = newCallback
        val started = SystemClock.elapsedRealtime()
        connectivity.requestNetwork(request, newCallback, timeoutMs.toInt())
        if (!ready.await(timeoutMs + 1000, TimeUnit.MILLISECONDS) || network == null) {
            release()
            // Refused at once is Android saying no (the app in the background, the WiFi off...), not a missing network
            val took = SystemClock.elapsedRealtime() - started
            EventLog.log("Wireless: $way request " + (if (took < 2_000) "refused at once ($took ms)" else "unanswered in ${took / 1000} s") + ", ${conditions()}")
            // Android says why only in its own log, which Shizuku can read
            if (took < 2_000) ShizukuAudio.wifiRefusals(appContext)?.lines()?.filter(String::isNotBlank)?.let { lines ->
                if (lines.isEmpty()) EventLog.log("Wireless: Android logged no reason")
                lines.forEach { EventLog.log("Wireless: Android: $it") }
            }
            return null
        }
        return network
    }

    /** What Android weighs before it takes a request for a network: the phone's WiFi, and whether the app shows. */
    private fun conditions(): String {
        val wifi = when (wifiManager?.isWifiEnabled) { true -> "WiFi on"; false -> "WiFi off"; null -> "WiFi unknown" }
        val info = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        val app = when {
            info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "app in the foreground"
            info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "app as a foreground service"
            else -> "app in the background (${info.importance})"
        }
        return "$wifi, $app"
    }

    fun release() {
        callback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        callback = null
    }

    companion object {
        /**
         * The ways to ask for a network of this security, in order; null when the phone can't join it. A WPA2/WPA3
         * network takes WPA2 clients, which every phone is: WPA3 only as the second try, on phones that have it.
         * An unknown mode is most likely a WPA one.
         */
        fun ways(security: WifiSecurityMode, wpa3: Boolean): List<Way>? = when (security) {
            WifiSecurityMode.OPEN -> listOf(Way.OPEN)
            WifiSecurityMode.WPA_PERSONAL, WifiSecurityMode.WPA2_PERSONAL, WifiSecurityMode.WPA_WPA2_PERSONAL -> listOf(Way.WPA2)
            WifiSecurityMode.WPA2_WPA3_PERSONAL, WifiSecurityMode.UNKNOWN_SECURITY_MODE ->
                if (wpa3) listOf(Way.WPA2, Way.WPA3) else listOf(Way.WPA2)
            WifiSecurityMode.WPA3_PERSONAL -> if (wpa3) listOf(Way.WPA3) else null
            else -> null
        }
    }
}
