package com.seyro.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.InetSocketAddress
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

object TunnelProbe {
    val latencyMs = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    internal fun evaluate(isVpn: Boolean, request: () -> Int): Boolean =
        isVpn && runCatching { request() == 204 }.getOrDefault(false)

    internal fun readStatus(input: java.io.InputStream): Int {
        val line = StringBuilder()
        repeat(1024) {
            val byte = input.read()
            if (byte == -1) throw java.io.EOFException("Incomplete HTTP status")
            if (byte == 10) {
                val match = Regex("HTTP/1\\.[01] ([1-5][0-9]{2})(?: [^\\r\\n]*)?\\r").matchEntire(line)
                    ?: throw java.io.IOException("Invalid HTTP status")
                return match.groupValues[1].toInt()
            }
            line.append(byte.toChar())
        }
        throw java.io.IOException("HTTP status too long")
    }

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
                    val host = "connectivitycheck.gstatic.com"
                    val addresses = network.getAllByName(host)
                    if (stopped()) return false
                    val address = addresses[attempt % addresses.size]
                    val socket = network.socketFactory.createSocket()
                    if (!cancellation.attach(socket)) return false
                    val code = try {
                        if (stopped()) return false
                        socket.connect(InetSocketAddress(address, 443), 4000)
                        socket.soTimeout = 4000
                        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                        (factory.createSocket(socket, host, 443, true) as SSLSocket).use { tls ->
                            tls.soTimeout = 4000
                            tls.sslParameters = tls.sslParameters.apply {
                                endpointIdentificationAlgorithm = "HTTPS"
                                serverNames = listOf(javax.net.ssl.SNIHostName(host))
                            }
                            if (stopped()) return false
                            tls.startHandshake()
                            tls.outputStream.write("GET /generate_204 HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            tls.outputStream.flush()
                            readStatus(tls.inputStream)
                        }
                    } finally {
                        cancellation.release(socket)
                    }
                    Diagnostics.detail(context, "HTTPS: HTTP $code")
                    if (code == 204 && !stopped()) latencyMs.value = android.os.SystemClock.elapsedRealtime() - started
                    code == 204 && !stopped()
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
