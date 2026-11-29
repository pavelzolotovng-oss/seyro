package com.seyro.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object TunnelProbe {
    internal fun evaluate(isVpn: Boolean, request: () -> Int): Boolean =
        isVpn && runCatching { request() == 204 }.getOrDefault(false)

    fun check(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return false
        if (manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) != true) return false
        return evaluate(true) {
            val connection = network.openConnection(URL("https://connectivitycheck.gstatic.com/generate_204")) as HttpsURLConnection
            try {
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.responseCode
            } finally { connection.disconnect() }
        }
    }
}
