package com.seyro.vpn

import android.net.VpnService
import java.lang.reflect.Proxy

/** Register before starting the native core; retain for the process lifetime. */
class SocketProtector(private val service: VpnService) {
    private val controllerClass = Class.forName("libXray.DialerController")
    private val callback = Proxy.newProxyInstance(controllerClass.classLoader, arrayOf(controllerClass)) { proxy, method, args ->
        when (method.name) {
            "protectFd" -> service.protect((args?.get(0) as Number).toInt())
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.get(0)
            "toString" -> "SEYRO socket protector"
            else -> throw UnsupportedOperationException(method.name)
        }
    }

    fun register() {
        Class.forName("libXray.LibXray")
            .getMethod("registerDialerController", controllerClass)
            .invoke(null, callback)
    }
}
