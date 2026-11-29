package com.seyro.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object TunnelProbe {
    val latencyMs = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    val latencyMs = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    internal fun evaluate(isVpn: Boolean, request: () -> Int): Boolean =
        isVpn && runCatching { request() == 204 }.getOrDefault(false)

    fun check(context: Context, cancelled: () -> Boolean = { false }): Boolean {
        latencyMs.value = null
        val manager = context.getSystemService(ConnectivityManager::class.java)
        repeat(4) { attempt ->
            if (cancelled()) return false
            val network = manager.activeNetwork
            if (network != null && manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                val ok = try {
            val started = android.os.SystemClock.elapsedRealtime()
            val started = android.os.SystemClock.elapsedRealtime()
            val connection = network.openConnection(URL("https://connectivitycheck.gstatic.com/generate_204")) as HttpsURLConnection
            try {
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                val code = connection.responseCode
                Diagnostics.detail(context, "HTTPS: HTTP $code")
                if (code == 204 && !cancelled()) latencyMs.value = android.os.SystemClock.elapsedRealtime() - started
                if (code == 204) latencyMs.value = (android.os.SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
                code == 204
            } finally { connection.disconnect() }
                } catch (e: Exception) {
                    Diagnostics.detail(context, "HTTPS: ${e.javaClass.simpleName}")
                    false
                }
                if (ok) return true
            } else {
                Diagnostics.detail(context, "VPN network: not active")
            }
            if (attempt < 3 && !cancelled()) Thread.sleep(1500)
        }
        latencyMs.value = null
        return false
    }
}
