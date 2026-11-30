package com.seyro.vpn

/** Confined to the VPN worker. Failed cleanup remains eligible for retry. */
internal class CleanupOnce {
    private var completed = false

    fun run(release: () -> Unit) {
        if (completed) return
        release()
        completed = true
    }
}
