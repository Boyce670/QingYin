package com.boyce.guangjian.camera

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException

internal enum class Security { OPEN, WPA2, WPA3 }
internal data class CameraHotspot(val name: String, val security: Security)

private val lumixName = Regex("""(?i)(?:DC-|DMC-)?(?:G[HFXM]?|S|FZ|LX|TZ|ZS)[0-9][A-Z0-9]*[-_].+""")
private val sonyName = Regex("""(?i)DIRECT-[^:]+:(?:ILCE|ILME|DSC|ZV|NEX|SLT|HDR|FDR|RX|MVC)[-_A-Z0-9 ].*""")

internal fun CameraBrand.matches(ssid: String) = when (this) {
    CameraBrand.SONY -> sonyName.matches(ssid) || ssid.startsWith("SONY-", true)
    CameraBrand.FUJIFILM -> ssid.startsWith("FUJIFILM-", true) || ssid.startsWith("FUJIFILM_", true)
    CameraBrand.PANASONIC -> ssid.startsWith("LUMIX", true) || lumixName.matches(ssid)
    CameraBrand.NIKON -> ssid.startsWith("NIKON", ignoreCase = true)
    CameraBrand.INSTA360 -> ssid.startsWith("Insta360", ignoreCase = true) ||
        ssid.startsWith("Luna", ignoreCase = true)
}

// Android may throttle active scans. Only use recent results and never persist SSIDs.
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal suspend fun Context.scanHotspots(brand: CameraBrand): List<CameraHotspot> {
    val wifi = getSystemService(WifiManager::class.java) ?: return emptyList()
    if (!wifi.isWifiEnabled) return emptyList()
    val ready = Channel<Unit>(Channel.CONFLATED)
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { ready.trySend(Unit) }
    }
    val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    else registerReceiver(receiver, filter)
    try {
        if (wifi.startScan()) withTimeoutOrNull(6500) { ready.receive() }
        val now = SystemClock.elapsedRealtime()
        return wifi.scanResults.filter { now - it.timestamp / 1000 in 0L..60_000L && brand.matches(it.SSID) }
            .sortedByDescending { it.level }.distinctBy { it.SSID }.mapNotNull {
                val security = when {
                    "PSK" in it.capabilities -> Security.WPA2
                    "SAE" in it.capabilities -> Security.WPA3
                    "WEP" in it.capabilities || "EAP" in it.capabilities -> return@mapNotNull null
                    else -> Security.OPEN
                }
                CameraHotspot(it.SSID, security)
            }
    } finally {
        unregisterReceiver(receiver)
    }
}

// Own the callback until the album closes. Never bind the process (or its cellular route)
// to an access point. A null hotspot means the user joined the camera in Android settings.
internal class CameraWifi(context: Context, private val lost: () -> Unit) : Closeable {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val available = Channel<Network?>(1)
    @Volatile private var selected: Network? = null
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (selected == null) {
                selected = network
                available.trySend(network)
            }
        }
        override fun onLost(network: Network) {
            if (network == selected) lost()
        }
        override fun onUnavailable() { available.trySend(null) }
    }

    suspend fun join(hotspot: CameraHotspot?, password: String): Network {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (hotspot == null) {
            manager.registerNetworkCallback(request.build(), callback)
        } else {
            val specifier = WifiNetworkSpecifier.Builder().setSsid(hotspot.name)
            when (hotspot.security) {
                Security.WPA2 -> specifier.setWpa2Passphrase(password)
                Security.WPA3 -> specifier.setWpa3Passphrase(password)
                Security.OPEN -> Unit
            }
            manager.requestNetwork(request.setNetworkSpecifier(specifier.build()).build(), callback, 45_000)
        }
        return withTimeoutOrNull(if (hotspot == null) 4_000L else 48_000L) { available.receive() }
            ?: throw IOException("Camera Wi-Fi unavailable")
    }

    override fun close() {
        runCatching { manager.unregisterNetworkCallback(callback) }
        available.close()
    }
}
