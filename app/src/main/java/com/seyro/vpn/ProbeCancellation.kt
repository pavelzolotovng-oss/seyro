package com.seyro.vpn

import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicReference

internal class ProbeCancellation {
    private val active = AtomicReference<HttpURLConnection?>(null)
    @Volatile private var cancelled = false
    fun isCancelled() = cancelled
    fun attach(connection: HttpURLConnection): Boolean {
        check(active.compareAndSet(null, connection))
        if (!cancelled) return true
        release(connection)
        return false
    }
    fun release(connection: HttpURLConnection) {
        if (active.compareAndSet(connection, null)) connection.disconnect()
    }
    fun cancel(disconnect: (() -> Unit) -> Unit = { it() }) {
        cancelled = true
        active.getAndSet(null)?.let { connection ->
            disconnect { runCatching { connection.disconnect() }; Unit }
        }
    }
}
