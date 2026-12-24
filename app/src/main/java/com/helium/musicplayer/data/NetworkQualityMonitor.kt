package com.helium.musicplayer.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.helium.musicplayer.core.model.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Monitors Wi-Fi vs Cellular network type and resolves LAN vs WAN server addresses
 * so home Wi-Fi automatically prefers localBaseUrl and lossless streaming.
 */
class NetworkQualityMonitor(private val context: Context) {

    private data class ReachabilityEntry(val reachable: Boolean, val checkedAtMs: Long)

    private val lanCache = ConcurrentHashMap<String, ReachabilityEntry>()

    fun isWifiConnected(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(true)
    }

    fun resolveBitrateAndFormat(config: ServerConfig): Pair<Int, String> {
        return if (isWifiConnected()) {
            config.maxBitRateKbps to config.preferredFormat
        } else {
            config.cellularMaxBitRateKbps to config.cellularFormat
        }
    }

    suspend fun resolvePreferredBaseUrl(config: ServerConfig): String {
        val local = config.localBaseUrl.trim()
        if (local.isEmpty() || !isWifiConnected()) {
            return config.baseUrl
        }
        val now = System.currentTimeMillis()
        val cached = lanCache[local]
        if (cached != null && now - cached.checkedAtMs < 60_000L) {
            return if (cached.reachable) local else config.baseUrl
        }
        val reachable = probeHostReachable(local)
        lanCache[local] = ReachabilityEntry(reachable, now)
        return if (reachable) local else config.baseUrl
    }

    fun clearLanCache() {
        lanCache.clear()
    }

    private suspend fun probeHostReachable(url: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "http://$url"
            val uri = URI(normalized)
            val host = uri.host ?: return@runCatching false
            val port = when {
                uri.port > 0 -> uri.port
                uri.scheme.equals("https", ignoreCase = true) -> 443
                else -> 80
            }
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 800)
            }
            true
        }.getOrDefault(false)
    }
}
