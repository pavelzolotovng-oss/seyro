package com.seyro.vpn

internal class CommandGate {
    @Volatile private var closed = false
    @Volatile private var destroyed = false
    fun isClosed() = closed
    @Synchronized fun admit(transition: () -> Boolean, enqueue: () -> Unit): Boolean {
        if (closed || !transition()) return false
        enqueue()
        return true
    }
    @Synchronized fun stop(transition: () -> Boolean, enqueue: () -> Unit): Boolean {
        if (closed || !transition()) return false
        closed = true
        enqueue()
        return true
    }
    @Synchronized fun destroy(enqueue: () -> Unit): Boolean {
        if (destroyed) return false
        destroyed = true
        closed = true
        enqueue()
        return true
    }
}
