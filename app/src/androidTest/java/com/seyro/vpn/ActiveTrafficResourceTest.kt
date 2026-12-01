package com.seyro.vpn

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress

class ActiveTrafficResourceTest {
 private val context = InstrumentationRegistry.getInstrumentation().targetContext
 private val manager = context.getSystemService(ConnectivityManager::class.java)
 private fun await(condition: () -> Boolean) {
  val deadline = SystemClock.elapsedRealtime() + 45000
  while (SystemClock.elapsedRealtime() < deadline) {
   if (condition()) return
   SystemClock.sleep(20)
  }
  fail("VPN lifecycle timeout")
 }
 private fun exercise(component: String, action: (android.net.Network) -> Unit) {
  assertNull(VpnService.prepare(context))
  val config = """{"log":{"loglevel":"warning"},"inbounds":[{"tag":"tun","protocol":"tun","settings":{"name":"seyro","MTU":1500}}],"outbounds":[{"tag":"proxy","protocol":"freedom"},{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[]}}"""
  val samples = mutableListOf<Int>()
  try {
   context.startForegroundService(Intent(context,SeyroVpnService::class.java).setAction(SeyroVpnService.START)
    .putExtra(SeyroVpnService.CONFIG,config).putExtra(SeyroVpnService.MTU,1500).putExtra(SeyroVpnService.RECONNECT,false))
   await { SeyroVpnService.state.value == "Подключено" && XrayEngine.running() }
   repeat(50) { index ->
    val network = checkNotNull(manager.activeNetwork)
    assertTrue(manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)
    val before = ResourceSnapshots.sockets()
    action(network)
    ResourceSnapshots.report(component,index,"traffic",ResourceSnapshots.sockets())
    ResourceSnapshots.finish(component,index,before,samples)
   }
  } finally {
   context.startService(Intent(context,SeyroVpnService::class.java).setAction(SeyroVpnService.STOP))
   await { SeyroVpnService.state.value == "Не подключено" && !XrayEngine.running() }
  }
  ResourceSnapshots.verify(samples)
 }
 @Test fun fiftyHttps() = exercise("HTTPS") { assertTrue(TunnelProbe.check(context)) }
 @Test fun fiftyDns() = exercise("DNS_TRAFFIC") { network ->
  assertTrue(network.getAllByName("connectivitycheck.gstatic.com").isNotEmpty())
 }
 @Test fun fiftyTcp() = exercise("TCP_TRAFFIC") { network ->
  val address = network.getAllByName("connectivitycheck.gstatic.com").first()
  network.socketFactory.createSocket().use { socket ->
   socket.connect(InetSocketAddress(address,80),4000)
   socket.soTimeout = 4000
   socket.getOutputStream().write("GET /generate_204 HTTP/1.1\r\nHost: connectivitycheck.gstatic.com\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
   socket.getOutputStream().flush()
   assertEquals(204,TunnelProbe.readStatus(socket.getInputStream()))
  }
 }
}
