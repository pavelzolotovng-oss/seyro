package com.seyro.vpn

internal class NativeOwner<T : Any> {
    private var registered = false
    private var owner: T? = null
    @Synchronized fun acquire(value: T, register: () -> Unit) {
        check(owner == null || owner === value)
        if (!registered) {
            register()
            registered = true
        }
        owner = value
    }
    @Synchronized fun <R> withOwner(default: R, action: (T) -> R): R =
        owner?.let(action) ?: default
    @Synchronized fun release(value: T, cleanup: () -> Unit) {
        if (owner !== value) return
        try { cleanup() } finally { owner = null }
    }
}
