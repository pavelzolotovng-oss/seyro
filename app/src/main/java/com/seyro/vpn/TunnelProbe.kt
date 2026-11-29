package com.seyro.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object TunnelProbe {
    internal fun evaluate(isVpn: Boolean, request: () -> Int): Boolean =
        isVpn && runCatching { request() == 204 }.getOrDefault(false)

    fun check(context: Context, cancelled: () -> Boolean = { false }): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        repeat(4) { attempt ->
            if (cancelled()) return false
            val network = manager.activeNetwork
            if (network != null && manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                val ok = evaluate(true) {
            val connection = network.openConnection(URL("https://connectivitycheck.gstatic.com/generate_204")) as HttpsURLConnection
            try {
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.responseCode
            } finally { connection.disconnect() }
                }
                if (ok) return true
            }
            if (attempt < 3 && !cancelled()) Thread.sleep(1500)
        }
        return false
    }
}
