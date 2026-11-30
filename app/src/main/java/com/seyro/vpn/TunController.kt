package com.seyro.vpn

import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.Closeable

/** Owns the Android descriptor; native code must duplicate it before retaining it. */
class TunController(private val service: VpnService) : Closeable {
    private var tunnel: ParcelFileDescriptor? = null

    @Synchronized
    fun establish(mtu: Int, configure: VpnService.Builder.() -> Unit, handoff: (Int) -> Unit) {
        require(mtu in 1280..9000)
        check(tunnel == null)
        val builder = service.Builder().setSession("SEYRO VPN").setMtu(mtu)
        builder.configure()
        val descriptor = checkNotNull(builder.establish()) { "VPN permission unavailable" }
        // Retain ownership before invoking native code. If startup throws after
        // partially starting Xray, the service must stop the core before closing
        // the Android tunnel in its shutdown path.
        tunnel = descriptor
        handoff(descriptor.fd)
    }

    @Synchronized
    fun descriptor(): Int = checkNotNull(tunnel).fd

    @Synchronized
    override fun close() {
        val current = tunnel
        tunnel = null
        current?.close()
    }
}
