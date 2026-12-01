package com.seyro.vpn

internal class NativeOwner<T : Any> {
    private var registered = false
    @Volatile private var owner: T? = null
    @Synchronized fun acquire(value: T, register: () -> Unit) {
        check(owner == null || owner === value)
        owner = value
        try {
            if (!registered) {
                register()
                registered = true
            }
        } catch (failure: Throwable) {
            owner = null
            throw failure
        }
    }
    fun <R> withOwner(default: R, action: (T) -> R): R =
        owner?.let(action) ?: default
    @Synchronized fun release(value: T, cleanup: () -> Unit) {
        if (owner !== value) return
        try { cleanup() } finally { owner = null }
    }
}
