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
 private fun remote(): android.os.Bundle {
  val endpoints = java.util.concurrent.LinkedBlockingQueue<android.os.IBinder>()
  val replies = java.util.concurrent.LinkedBlockingQueue<android.os.Bundle>()
  val receiver = android.os.Messenger(android.os.Handler(android.os.Looper.getMainLooper()) { message ->
   if (message.what == VpnSnapshotBridge.RESOURCES && message.sendingUid == context.applicationInfo.uid) replies.offer(message.data)
   true
  })
  val connection = object : android.content.ServiceConnection {
   override fun onServiceConnected(name: android.content.ComponentName, binder: android.os.IBinder) { endpoints.offer(binder) }
   override fun onServiceDisconnected(name: android.content.ComponentName) {}
  }
  try {
   check(context.bindService(Intent(context,VpnSnapshotBridge::class.java),connection,0))
   val binder = checkNotNull(endpoints.poll(5,java.util.concurrent.TimeUnit.SECONDS))
   android.os.Messenger(binder).send(android.os.Message.obtain(null,VpnSnapshotBridge.READ).apply {
    arg1 = VpnSnapshotBridge.RESOURCE_REPORT
    replyTo = receiver
   })
   return checkNotNull(replies.poll(5,java.util.concurrent.TimeUnit.SECONDS)).also {
    assertTrue(it.getInt("pid") > 0)
    assertNotEquals(android.os.Process.myPid(),it.getInt("pid"))
   }
  } finally { runCatching { context.unbindService(connection) } }
 }
 private fun sockets(): Map<String,String> {
  val data = checkNotNull(remote().getBundle("sockets"))
  return data.keySet().associateWith { checkNotNull(data.getString(it)) }
 }
 private fun vpnPid(): String {
  val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("pidof " + context.packageName + ":vpn")
  return android.os.ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText().trim() }
 }
 private fun await(condition: () -> Boolean) {
  val deadline = SystemClock.elapsedRealtime() + 45000
  while (SystemClock.elapsedRealtime() < deadline) {
   if (condition()) return
   SystemClock.sleep(20)
  }
  fail("VPN lifecycle timeout")
 }
 private fun exercise(component: String, idleRegression: Boolean = false, action: (android.net.Network) -> Unit) {
  assertNull(VpnService.prepare(context))
  val config = """{"env":{"SEYRO_UDP_TRACE":"1"},"log":{"loglevel":"warning"},"inbounds":[{"tag":"tun","protocol":"tun","settings":{"name":"seyro","MTU":1500}}],"outbounds":[{"tag":"proxy","protocol":"freedom"},{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[]}}"""
  val samples = mutableListOf<Int>()
  val baseline = ResourceSnapshots.sockets()
  try {
   context.startForegroundService(Intent(context,SeyroVpnService::class.java).setAction(SeyroVpnService.START)
    .putExtra(SeyroVpnService.CONFIG,config).putExtra(SeyroVpnService.MTU,1500).putExtra(SeyroVpnService.RECONNECT,false))
   await { runCatching { remote().let { it.getString("phase") == "Подключено" && it.getBoolean("running") } }.getOrDefault(false) }
   // CONNECTED precedes the first successful stats samples and gRPC connection.
   await { runCatching { remote().getBoolean("statsReady") }.getOrDefault(false) }
   val active = sockets()
   ResourceSnapshots.details(component,0,"active_baseline",active)
   val activeBaseline = active.values.toSet()
   repeat(50) { index ->
    val network = checkNotNull(manager.activeNetwork)
    assertTrue(manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)
    val before = sockets()
    action(network)
    ResourceSnapshots.report(component,index,"traffic",sockets())
    SystemClock.sleep(100)
    val after = sockets()
    ResourceSnapshots.report(component,index,"before",before)
    ResourceSnapshots.report(component,index,"stop",after)
    samples.add(after.size)
   }
   if (idleRegression) {
    val peak = sockets()
    ResourceSnapshots.details(component,0,"idle_begin",peak)
    repeat(33) { minute ->
     SystemClock.sleep(10000)
     val state = remote()
     assertTrue(state.getBoolean("running"))
     assertEquals("Подключено", state.getString("phase"))
     ResourceSnapshots.report(component,minute,"idle",sockets())
    }
    val remaining = sockets()
    ResourceSnapshots.details(component,0,"idle_end",remaining)
    val retained = remaining.values.toSet().intersect(peak.values.toSet() - activeBaseline)
    ResourceSnapshots.details(component,0,"retained_owner",remaining.filterValues { it in retained })
    assertTrue("Retained burst sockets after 330 seconds: $retained", retained.isEmpty())
    assertTrue(TunnelProbe.check(context))
   }
  } finally {
   context.startService(Intent(context,SeyroVpnService::class.java).setAction(SeyroVpnService.STOP))
   await { vpnPid().isEmpty() }
   SystemClock.sleep(1000)
   assertTrue("VPN process recreated after STOP", vpnPid().isEmpty())
   ResourceSnapshots.report(component,0,"initial",baseline)
   val stopped = ResourceSnapshots.sockets()
   ResourceSnapshots.report(component,0,"core_stopped",stopped)
   ResourceSnapshots.details(component,0,"core_stopped",stopped)
   if (idleRegression) {
    val retainedAfterStop = stopped.values.toSet() - baseline.values.toSet()
    assertTrue("New sockets still open after STOP: $retainedAfterStop", retainedAfterStop.isEmpty())
   }
  }
  if (!idleRegression) ResourceSnapshots.verify(samples)
  else assertEquals(50, samples.size)
 }
 @Test fun fiftyHttps() = exercise("HTTPS") { assertTrue(TunnelProbe.check(context)) }
 @Test fun fiftyDns() = exercise("DNS_TRAFFIC") { dnsQuery(it) }
 @Test fun dnsIdleRegression() = exercise("DNS_IDLE", true) { dnsQuery(it) }
 @Test fun parallelDns() = exercise("DNS_PARALLEL") { network ->
  val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
  try {
   val ids = (0 until 4).map { java.security.SecureRandom().nextInt(16384) + it * 16384 }
   val gate = java.util.concurrent.CyclicBarrier(4)
   val jobs = ids.map { id -> pool.submit { gate.await(5, java.util.concurrent.TimeUnit.SECONDS); dnsQuery(network, id) } }
   jobs.forEach { it.get(15, java.util.concurrent.TimeUnit.SECONDS) }
  } finally {
   pool.shutdownNow()
   assertTrue("DNS workers retained", pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS))
  }
 }
 private val fixtureSequence = java.util.concurrent.atomic.AtomicInteger(0)
 @Test fun controlledUdpDns() = exercise("DNS_FIXTURE", true) { network ->
  val port = requireNotNull(InstrumentationRegistry.getArguments().getString("udpDnsPort")).toInt()
  val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
  try {
   val gate = java.util.concurrent.CyclicBarrier(4)
   val jobs = (0 until 4).map { index ->
    val id = 10000 + fixtureSequence.getAndIncrement()
    pool.submit { gate.await(5, java.util.concurrent.TimeUnit.SECONDS); dnsQuery(network, id, "10.0.2.2", port, "test.local") }
   }
   jobs.forEach { it.get(15, java.util.concurrent.TimeUnit.SECONDS) }
  } finally {
   pool.shutdownNow()
   assertTrue("Fixture workers retained", pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS))
  }
 }
 private fun dnsQuery(network: android.net.Network, id: Int = java.security.SecureRandom().nextInt(65536), host: String = "1.1.1.1", port: Int = 53, name: String = "connectivitycheck.gstatic.com") {
  // Send a real DNS wire query rather than using Android's resolver cache.
  val query = java.io.ByteArrayOutputStream()
  val out = java.io.DataOutputStream(query)
  out.writeShort(id)
  out.writeShort(0x0100)
  out.writeShort(1)
  repeat(3) { out.writeShort(0) }
  name.split('.').forEach {
   out.writeByte(it.length)
   out.writeBytes(it)
  }
  out.writeByte(0)
  out.writeShort(1)
  out.writeShort(1)
  java.net.DatagramSocket(null).use { socket ->
   network.bindSocket(socket)
   socket.connect(java.net.InetAddress.getByName(host),port)
   socket.soTimeout = 4000
   val bytes = query.toByteArray()
   socket.send(java.net.DatagramPacket(bytes,bytes.size))
   val response = java.net.DatagramPacket(ByteArray(4096),4096)
   android.util.Log.i("SEYRO_DNS_TRACE", "send id=$id local=${socket.localPort} remote=${socket.remoteSocketAddress} network=$network")
   try {
    socket.receive(response)
   } catch (e: java.net.SocketTimeoutException) {
    android.util.Log.e("SEYRO_DNS_TRACE", "timeout id=$id local=${socket.localPort} remote=${socket.remoteSocketAddress} network=$network", e)
    throw e
   }
   android.util.Log.i("SEYRO_DNS_TRACE", "receive id=$id bytes=${response.length} source=${response.socketAddress}")
   assertTrue(response.length >= 12)
   val input = java.io.DataInputStream(java.io.ByteArrayInputStream(response.data,0,response.length))
   assertEquals(id,input.readUnsignedShort())
   val flags = input.readUnsignedShort()
   assertTrue(flags and 0x8000 != 0)
   assertEquals(0,flags and 0x000f)
   assertEquals(1,input.readUnsignedShort())
   assertTrue(input.readUnsignedShort() > 0)
   if (name == "test.local") {
    // Verify the complete deterministic response, not only its transaction ID.
    val expected = bytes.copyOf()
    expected[2] = 0x81.toByte()
    expected[3] = 0x80.toByte()
    expected[7] = 1
    val answer = byteArrayOf(0xc0.toByte(), 0x0c, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 127, 0, 0, 1)
    assertArrayEquals("Fixture response id=$id", expected + answer, response.data.copyOfRange(0, response.length))
    synchronized(fixtureSequence) {
     InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply { putString("stream", "\nSEYRO_FIXTURE_ACK,$id\n") })
    }
   }
  }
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
