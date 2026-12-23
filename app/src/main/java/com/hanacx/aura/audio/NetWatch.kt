package com.hanacx.aura.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext

/**
 * Tracks the default network so streaming code can wait for a connection instead of hammering a dead one,
 * and reconnect the moment Wi-Fi / mobile data comes back or the device switches between them.
 */
object NetWatch {
    @Volatile private var started = false
    /** True when the system reports a default network that has validated internet access. */
    var online by mutableStateOf(true); private set
    /** "Wi-Fi", "มือถือ", "อีเธอร์เน็ต/USB", "VPN" or "ออฟไลน์" — for the diagnostic log and UI. */
    var kind by mutableStateOf("?"); private set
    /** Bumped every time the default network changes (switch Wi-Fi <-> mobile) so players can reconnect at once. */
    @Volatile var epoch = 0; private set

    fun start(ctx: Context) {
        if (started) return
        started = true
        val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        fun describe(c: NetworkCapabilities?): String = when {
            c == null -> "ออฟไลน์"
            c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "มือถือ"
            c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "อีเธอร์เน็ต/USB"
            c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "อื่นๆ"
        }
        runCatching {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            kind = describe(caps)
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { epoch++ }
                override fun onCapabilitiesChanged(network: Network, c: NetworkCapabilities) {
                    online = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    kind = describe(c)
                }
                override fun onLost(network: Network) { online = false; kind = "ออฟไลน์" }
            })
        }
    }

    /** Suspends until the network is back (or the coroutine is cancelled). Returns the number of ms waited. */
    suspend fun awaitOnline(): Long {
        val t0 = System.currentTimeMillis()
        while (coroutineContext.isActive && !online) delay(400)
        return System.currentTimeMillis() - t0
    }
}
