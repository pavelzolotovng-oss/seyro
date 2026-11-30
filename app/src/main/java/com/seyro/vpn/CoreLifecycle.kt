package com.seyro.vpn

/** Called on the VPN worker; never owns or closes the Android TUN. */
internal class CoreLifecycle(
    private val running: () -> Boolean,
    private val stopNative: () -> Unit,
    private val startNative: (String) -> Unit,
    private val stopping: () -> Boolean
) {
    fun start(config: String) {
        check(!stopping())
        check(!running())
        startNative(config)
        check(running()) { "Native core did not start" }
    }

    fun stop() {
        if (running()) stopNative()
        check(!running())
    }

    fun restart(config: String): Boolean {
        stop()
        if (stopping()) return false
        start(config)
        return true
    }
}
