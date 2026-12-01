package com.seyro.vpn

import android.net.VpnService
import java.lang.reflect.Proxy
import java.lang.ref.WeakReference

/** One native callback per process; the active service is replaceable. */
class SocketProtector(service: VpnService) {
    private val serviceRef = WeakReference(service)
    private val calls = java.util.concurrent.atomic.AtomicInteger()

    companion object {
        private val owners = NativeOwner<SocketProtector>()
        private val controllerClass by lazy { Class.forName("libXray.DialerController") }
        private val callback by lazy {
            Proxy.newProxyInstance(controllerClass.classLoader, arrayOf(controllerClass)) { proxy, method, args ->
                when (method.name) {
                    "protectFd" -> owners.withOwner(false) { it.protect((args?.get(0) as Number).toInt()) }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.get(0)
                    "toString" -> "SEYRO socket protector"
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
        }
    }

    private fun protect(fd: Int): Boolean {
        val service = serviceRef.get() ?: return false
        val ok = service.protect(fd)
        if (!ok || calls.incrementAndGet() <= 5) Diagnostics.detail(service, "protectFd: " + if (ok) "OK" else "FAIL")
        return ok
    }

    fun configureDns(address: String) {
        check(owners.withOwner(false) { it === this })
        val endpoint = if (address.contains(":")) "[$address]:53" else "$address:53"
        Class.forName("libXray.LibXray").getMethod("setDNS", controllerClass, String::class.java).invoke(null, callback, endpoint)
        serviceRef.get()?.let { Diagnostics.detail(it, "Native DNS configured: $endpoint") }
    }

    fun resetDns() {
        try {
            owners.release(this) {
                Class.forName("libXray.LibXray").getMethod("resetDNS").invoke(null)
            }
        } finally { serviceRef.clear() }
    }

    fun register() {
        owners.acquire(this) {
            Class.forName("libXray.LibXray").getMethod("registerDialerController", controllerClass).invoke(null, callback)
        }
    }
}
