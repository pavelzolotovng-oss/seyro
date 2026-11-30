package com.seyro.vpn

import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

internal class DeferredNetworkCheck(private val worker: ScheduledExecutorService, private val delayMs: Long = 3000) {
    private var owner: Any? = null
    private var pending: ScheduledFuture<*>? = null
    @Synchronized fun activate(value: Any) { clear(); owner = value }
    @Synchronized fun clear() { owner = null; pending?.cancel(false); pending = null }
    @Synchronized fun schedule(value: Any, action: () -> Unit) {
        if (owner !== value || pending != null) return
        try {
            pending = worker.schedule({
                val valid = synchronized(this) {
                    if (owner !== value) false else { pending = null; true }
                }
                if (valid) action()
            }, delayMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) { pending = null }
    }
}
