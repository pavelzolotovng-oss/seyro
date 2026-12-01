package com.seyro.vpn

import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicReference

internal class ProbeCancellation {
    private val active = AtomicReference<Any?>(null)
    @Volatile private var cancelled = false
    fun isCancelled() = cancelled
    fun attach(connection: Any): Boolean {
        check(active.compareAndSet(null, connection))
        if (!cancelled) return true
        release(connection)
        return false
    }
    fun release(connection: Any) {
        if (active.compareAndSet(connection, null)) close(connection)
    }
    private fun close(connection: Any) {
        when (connection) {
            is java.io.Closeable -> connection.close()
            is HttpURLConnection -> connection.disconnect()
            else -> error("Unsupported probe resource")
        }
    }
    fun cancel(disconnect: (() -> Unit) -> Unit = { it() }) {
        cancelled = true
        active.getAndSet(null)?.let { connection ->
            disconnect { runCatching { close(connection) }; Unit }
        }
    }
}
