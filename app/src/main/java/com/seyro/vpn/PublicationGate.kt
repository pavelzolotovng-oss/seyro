package com.seyro.vpn

internal class PublicationGate<T : Any> {
    private var active: T? = null
    @Synchronized fun activate(owner: T) { check(active == null); active = owner }
    @Synchronized fun publish(owner: T, action: () -> Unit) {
        if (active === owner) action()
    }
    @Synchronized fun clear(reset: () -> Unit): T? {
        val old = active
        active = null
        reset()
        return old
    }
}
