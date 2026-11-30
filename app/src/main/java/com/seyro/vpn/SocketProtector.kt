package com.seyro.vpn

import android.net.VpnService
import java.lang.reflect.Proxy

/** Register before starting the native core; retain for the process lifetime. */
class SocketProtector(service: VpnService) {
    private val serviceRef = java.lang.ref.WeakReference(service)
    private val calls = java.util.concurrent.atomic.AtomicInteger()
    private val controllerClass = Class.forName("libXray.DialerController")
    private val callback = Proxy.newProxyInstance(controllerClass.classLoader, arrayOf(controllerClass)) { proxy, method, args ->
        when (method.name) {
            "protectFd" -> {
                val service = serviceRef.get()
                val ok = service?.protect((args?.get(0) as Number).toInt()) ?: false
                if (service != null && (!ok || calls.incrementAndGet() <= 5)) Diagnostics.detail(service, "protectFd: " + if (ok) "OK" else "FAIL")
                ok
            }
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.get(0)
            "toString" -> "SEYRO socket protector"
            else -> throw UnsupportedOperationException(method.name)
        }
    }

    fun configureDns(address: String) {
        val endpoint = if (address.contains(":")) "[$address]:53" else "$address:53"
        Class.forName("libXray.LibXray").getMethod("setDNS", controllerClass, String::class.java).invoke(null, callback, endpoint)
        serviceRef.get()?.let { Diagnostics.detail(it, "Native DNS configured: $endpoint") }
    }

    fun resetDns() {
        Class.forName("libXray.LibXray").getMethod("resetDNS").invoke(null)
    }

    fun register() {
        Class.forName("libXray.LibXray")
            .getMethod("registerDialerController", controllerClass)
            .invoke(null, callback)
    }
}
