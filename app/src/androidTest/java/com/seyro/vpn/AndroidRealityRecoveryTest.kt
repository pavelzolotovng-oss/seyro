package com.seyro.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidRealityRecoveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun config(name: String): String = String(Base64.decode(
        requireNotNull(InstrumentationRegistry.getArguments().getString(name)), Base64.DEFAULT), Charsets.UTF_8)
    private fun report(stage: String) {
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\nSEYRO_REALITY_STAGE,$stage\n") })
    }
    private fun await(label: String, timeout: Long = 180000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(200)
        }
        fail("$label: phase=${SeyroVpnService.state.value}")
    }
    private fun connected() = SeyroVpnService.state.value == "Подключено" && XrayEngine.running()
    @Test fun automaticTransportRecovery() {
        assertNull(VpnService.prepare(context))
        try {
            context.startForegroundService(Intent(context, SeyroVpnService::class.java)
                .setAction(SeyroVpnService.START)
                .putExtra(SeyroVpnService.CONFIG, config("tcp"))
                .putExtra(SeyroVpnService.FALLBACK, config("xhttp"))
                .putExtra(SeyroVpnService.RECONNECT, true))
            await("Initial TCP") { connected() }
            assertTrue("TCP HTTPS", TunnelProbe.check(context))
            report("TCP_CONNECTED")
            await("TCP outage observed") { SeyroVpnService.state.value == "VPN: нет ответа" }
            await("Automatic XHTTP recovery") { connected() }
            assertTrue("XHTTP HTTPS", TunnelProbe.check(context))
            report("XHTTP_CONNECTED")
            await("XHTTP outage observed") { SeyroVpnService.state.value == "VPN: нет ответа" }
            await("Automatic TCP recovery") { connected() }
            assertTrue("Recovered TCP HTTPS", TunnelProbe.check(context))
            report("TCP_RECOVERED")
            if (InstrumentationRegistry.getArguments().getString("networkStress") == "true") {
                val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
                fun underlying(transport: Int) = cm.allNetworks.any { n ->
                    cm.getNetworkCapabilities(n)?.let { it.hasTransport(transport) && it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) } == true
                }
                await("Initial Wi-Fi") { underlying(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                report("NETWORK_SWITCH_READY")
                await("Wi-Fi removed") { !underlying(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                await("Cellular available") { underlying(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) }
                await("Cellular VPN traffic") { connected() && TunnelProbe.check(context) }
                report("CELLULAR_RECOVERED")
                await("Wi-Fi restored") { underlying(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                await("Wi-Fi VPN traffic") { connected() && TunnelProbe.check(context) }
                report("WIFI_RECOVERED")
                await("All networks removed") { cm.allNetworks.none { n ->
                    cm.getNetworkCapabilities(n)?.let { it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) && !it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) } == true
                } }
                assertFalse("HTTPS must fail without underlying network", TunnelProbe.check(context))
                report("OFFLINE_CONFIRMED")
                await("Network restored") { underlying(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                await("VPN after complete outage") { connected() && TunnelProbe.check(context) }
                report("NETWORK_RECOVERED")
            }
        } finally {
            context.startService(Intent(context, SeyroVpnService::class.java).setAction(SeyroVpnService.STOP))
            await("STOP", 45000) { SeyroVpnService.state.value == "Не подключено" && !XrayEngine.running() }
        }
        report("STOPPED")
    }
}
