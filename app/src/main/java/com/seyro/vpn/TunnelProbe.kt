package com.seyro.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object TunnelProbe {
    val latencyMs = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    internal fun evaluate(isVpn: Boolean, request: () -> Int): Boolean =
        isVpn && runCatching { request() == 204 }.getOrDefault(false)

    fun check(context: Context, cancelled: () -> Boolean = { false }): Boolean {
        return check(context, ProbeCancellation(), cancelled)
    }

    internal fun check(context: Context, cancellation: ProbeCancellation, cancelled: () -> Boolean): Boolean {
        fun stopped() = cancellation.isCancelled() || cancelled()
        latencyMs.value = null
        val manager = context.getSystemService(ConnectivityManager::class.java)
        repeat(4) { attempt ->
            if (stopped()) return false
            val network = manager.activeNetwork
            if (network != null && manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
                val ok = try {
            val started = android.os.SystemClock.elapsedRealtime()
            val connection = network.openConnection(URL("https://connectivitycheck.gstatic.com/generate_204")) as HttpsURLConnection
            if (!cancellation.attach(connection)) return false
            try {
                if (stopped()) return false
                connection.connectTimeout = 4000
                connection.readTimeout = 4000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                // A probe never reuses a connection across VPN generations.
                connection.setRequestProperty("Connection", "close")
                val code = connection.responseCode
                Diagnostics.detail(context, "HTTPS: HTTP $code")
                if (code == 204 && !stopped()) latencyMs.value = android.os.SystemClock.elapsedRealtime() - started
                code == 204 && !stopped()
            } finally { cancellation.release(connection) }
                } catch (e: Exception) {
                    Diagnostics.detail(context, "HTTPS: ${e.javaClass.simpleName}")
                    false
                }
                if (ok) return true
            } else {
                Diagnostics.detail(context, "VPN network: not active")
            }
            if (attempt < 3) repeat(15) {
                if (stopped()) return false
                Thread.sleep(100)
            }
        }
        latencyMs.value = null
        return false
    }
}
