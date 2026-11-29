package com.seyro.vpn
import org.junit.Assert.*
import org.junit.Test

class TunnelProbeTest {
    @Test fun rejectsNonVpn() {
        assertFalse(TunnelProbe.evaluate(false) { throw AssertionError("Request must not run") })
    }
    @Test fun checksStatus() {
        assertTrue(TunnelProbe.evaluate(true) { 204 })
        assertFalse(TunnelProbe.evaluate(true) { 302 })
        assertFalse(TunnelProbe.evaluate(true) { 200 })
    }
    @Test fun handlesTimeout() {
        assertFalse(TunnelProbe.evaluate(true) { throw java.net.SocketTimeoutException() })
    }
    @Test fun fallbackPolicy() {
        val tcp = "vless://11111111-1111-4111-8111-111111111111@example.com:443?security=reality&sni=example.com&pbk=" + "A".repeat(43) + "&type=tcp"
        val xhttp = tcp.replace("type=tcp", "type=xhttp")
        val primary = requireNotNull(TransportSelector.choose(tcp,listOf(tcp,xhttp),"Авто",1500,true,true))
        assertEquals("xhttp", TransportSelector.fallback(primary,listOf(tcp,xhttp),"Авто",1500,true,true)?.transport)
        assertNull(TransportSelector.fallback(primary,listOf(tcp,xhttp),"Reality TCP",1500,true,true))
        assertNull(TransportSelector.fallback(primary,listOf(tcp),"Авто",1500,true,true))
    }
}
