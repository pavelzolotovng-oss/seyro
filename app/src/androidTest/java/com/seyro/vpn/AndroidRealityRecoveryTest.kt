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
        fail("$label: phase=${phase()}")
    }
    // One binding and reply endpoint per VPN lifetime, not per status poll.
    private val endpoints = java.util.concurrent.LinkedBlockingQueue<android.os.IBinder>()
    private val replies = java.util.concurrent.LinkedBlockingQueue<Bundle>()
    private val receiver = android.os.Messenger(android.os.Handler(android.os.Looper.getMainLooper()) { message ->
        if (message.what == VpnSnapshotBridge.RESOURCES && message.sendingUid == context.applicationInfo.uid) replies.offer(message.data)
        true
    })
    private var connection: android.content.ServiceConnection? = null
    private var endpoint: android.os.Messenger? = null

    private fun closeRemote() {
        val active = connection
        connection = null
        endpoint = null
        try {
            if (active != null) context.unbindService(active)
        } finally {
            endpoints.clear()
            replies.clear()
        }
    }

    private fun remote(): Bundle {
        try {
            if (connection == null) {
                val active = object : android.content.ServiceConnection {
                    override fun onServiceConnected(name: android.content.ComponentName, binder: android.os.IBinder) {
                        endpoints.offer(binder)
                    }
                    override fun onServiceDisconnected(name: android.content.ComponentName) {}
                }
                check(context.bindService(Intent(context, VpnSnapshotBridge::class.java), active, 0))
                connection = active
                endpoint = android.os.Messenger(checkNotNull(endpoints.poll(5, java.util.concurrent.TimeUnit.SECONDS)))
            }
            checkNotNull(endpoint).send(
                android.os.Message.obtain(null, VpnSnapshotBridge.READ).apply {
                    arg1 = VpnSnapshotBridge.RESOURCE_REPORT
                    replyTo = receiver
                })
            return checkNotNull(replies.poll(5, java.util.concurrent.TimeUnit.SECONDS)).also {
                assertTrue(it.getInt("pid") > 0)
                assertNotEquals(android.os.Process.myPid(), it.getInt("pid"))
            }
        } catch (failure: Exception) {
            closeRemote()
            throw failure
        }
    }
    private fun phase() = runCatching { remote().getString("phase") }.getOrNull()
    private fun connected() = runCatching { remote().let { it.getString("phase") == "Подключено" && it.getBoolean("running") } }.getOrDefault(false)
    private fun vpnPid(): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand("pidof " + context.packageName + ":vpn")
    ).bufferedReader().use { it.readText().trim() }
    private fun remoteResources(): List<Long> = remote().let { b ->
        listOf("fd", "tun", "threads", "javaKiB", "nativeKiB", "pssKiB").map { key ->
            (b.get(key) as Number).toLong().also { assertTrue("Invalid $key", it >= 0) }
        }
    }
    private fun preExit(pid: Int, started: Long): List<Long> {
        val data = org.json.JSONObject(java.io.File(context.filesDir, "vpn-pre-exit.json").readText())
        assertEquals(pid, data.getInt("pid"))
        assertEquals(started, data.getLong("processStartedAt"))
        assertEquals(0, data.getInt("tun"))
        report("PRE_EXIT,$data")
        val owners = data.getJSONArray("threadOwners")
        assertTrue("Missing VPN thread owners", owners.length() > 0)
        for (i in 0 until owners.length()) report("VPN_THREAD_OWNER,${owners.getJSONObject(i)}")
        val javaOwners = data.getJSONArray("javaThreadOwners")
        assertTrue("Missing VPN Java thread owners", javaOwners.length() > 0)
        for (i in 0 until javaOwners.length()) report("VPN_JAVA_THREAD,${javaOwners.getJSONObject(i)}")
        val goRuntime = data.getString("goRuntime")
        assertFalse("Missing VPN Go profile", goRuntime.startsWith("unavailable"))
        goRuntime.lineSequence().forEach { report("VPN_GO_RUNTIME,$it") }
        return listOf("fd", "tun", "threads", "javaKiB", "nativeKiB", "pssKiB").map { data.getLong(it) }
    }
    private fun resources(): List<Long> {
        val files = checkNotNull(java.io.File("/proc/self/fd").listFiles())
        val tun = files.count { runCatching { android.system.Os.readlink(it.path).substringAfterLast('/') == "tun" }.getOrDefault(false) }
        val rt = Runtime.getRuntime()
        val mem = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
        return listOf(files.size.toLong(), tun.toLong(), checkNotNull(java.io.File("/proc/self/task").list()).size.toLong(),
            (rt.totalMemory() - rt.freeMemory()) / 1024, android.os.Debug.getNativeHeapAllocatedSize() / 1024, mem.totalPss.toLong())
    }
    private fun resourceOwners(stage: String) {
        val fds = checkNotNull(java.io.File("/proc/self/fd").listFiles())
        for (fd in fds.sortedBy { it.name.toIntOrNull() ?: -1 }) {
            val target = runCatching { android.system.Os.readlink(fd.path) }.getOrNull() ?: continue
            report("FD_OWNER,$stage,${fd.name},$target")
            val info = runCatching { java.io.File("/proc/self/fdinfo/${fd.name}").readText().trim().replace("\n", ";") }.getOrDefault("unavailable")
            report("FD_INFO,$stage,${fd.name},$info")
        }
        for ((thread, stack) in Thread.getAllStackTraces().entries.sortedBy { it.key.id }) {
            report("JAVA_THREAD,$stage,${thread.id},${thread.name},${thread.state},daemon=${thread.isDaemon}")
            stack.forEach { frame -> report("JAVA_STACK,$stage,${thread.id},$frame") }
        }
        // Native runtime ownership is captured in the VPN process pre-exit snapshot.
        // Never initialize gomobile in the instrumentation/UI process.
        val tasks = checkNotNull(java.io.File("/proc/self/task").listFiles())
        for (task in tasks.sortedBy { it.name.toIntOrNull() ?: -1 }) {
            val name = runCatching { java.io.File(task, "comm").readText().trim() }.getOrNull() ?: continue
            val wait = runCatching { java.io.File(task, "wchan").readText().trim() }.getOrDefault("unavailable")
            report("THREAD_OWNER,$stage,${task.name},$name,$wait")
        }
    }
    @Test fun automaticTransportRecovery() {
        assertNull(VpnService.prepare(context))
        Runtime.getRuntime().gc()
        SystemClock.sleep(1000)
        val idleBaseline = resources()
        report("IDLE_BASELINE,$idleBaseline")
        resourceOwners("cold_baseline")
        val warmStops = mutableListOf<List<Long>>()
        val coldSockets = ResourceSnapshots.sockets().values.toSet()
        val remoteStops = mutableListOf<List<Long>>()
        repeat(5) { cycle ->
            var identity: Bundle? = null
            try {
                context.startForegroundService(Intent(context, SeyroVpnService::class.java)
                    .setAction(SeyroVpnService.START)
                    .putExtra(SeyroVpnService.CONFIG, """{"inbounds":[{"tag":"tun","protocol":"tun","settings":{"name":"seyro","MTU":1500}}],"outbounds":[{"tag":"proxy","protocol":"freedom"},{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[]}}""")
                    .putExtra(SeyroVpnService.RECONNECT, false))
                await("Warm cycle $cycle connected") { connected() }
                identity = remote()
                assertTrue("Warm cycle HTTPS", TunnelProbe.check(context))
            } finally {
                closeRemote()
                context.startService(Intent(context, SeyroVpnService::class.java).setAction(SeyroVpnService.STOP))
                await("Warm cycle STOP", 45000) { vpnPid().isEmpty() }
            }
            val owner = checkNotNull(identity)
            val exit = preExit(owner.getInt("pid"), owner.getLong("processStartedAt"))
            remoteStops.add(exit)
            val exitLimits = listOf(0L, 0L, 0L, 8192L, 16384L, 32768L)
            for (i in exitLimits.indices) assertTrue("VPN pre-exit growth metric $i: $remoteStops", exit[i] <= remoteStops.first()[i] + exitLimits[i])
            Runtime.getRuntime().gc()
            SystemClock.sleep(3000)
            val sample = resources()
            warmStops.add(sample)
            report("WARM_STOP,$cycle,$sample")
            resourceOwners("warm_stop_$cycle")
            report("WARM_STOP_DIAGNOSTICS_COMPLETE,$cycle")
            assertEquals("Warm cycle TUN retained", 0L, sample[1])
            assertTrue("Warm cycle sockets retained", (ResourceSnapshots.sockets().values.toSet() - coldSockets).isEmpty())
            if (cycle > 0) {
                val limits = listOf(0L, 0L, 0L, 8192L, 16384L, 32768L)
                for (i in limits.indices) assertTrue("Warm cycle growth metric $i: $warmStops", sample[i] <= warmStops.first()[i] + limits[i])
            }
        }
        val warmBaseline = warmStops.first()
        report("WARM_BASELINE,$warmBaseline")
        var finalIdentity: Bundle? = null
        try {
            context.startForegroundService(Intent(context, SeyroVpnService::class.java)
                .setAction(SeyroVpnService.START)
                .putExtra(SeyroVpnService.CONFIG, config("tcp"))
                .putExtra(SeyroVpnService.FALLBACK, config("xhttp"))
                .putExtra(SeyroVpnService.RECONNECT, true))
            await("Initial TCP") { connected() }
            finalIdentity = remote()
            assertTrue("TCP HTTPS", TunnelProbe.check(context))
            report("TCP_CONNECTED")
            resourceOwners("first_connected")
            await("TCP outage observed") { phase() == "VPN: нет ответа" }
            await("Automatic XHTTP recovery") { connected() }
            assertTrue("XHTTP HTTPS", TunnelProbe.check(context))
            report("XHTTP_CONNECTED")
            await("XHTTP outage observed") { phase() == "VPN: нет ответа" }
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
                for (cycle in 1..3) {
                    report("LTE_READY,$cycle")
                    await("LTE cycle $cycle: Wi-Fi removed") { !underlying(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                    await("LTE cycle $cycle: cellular available") { underlying(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) }
                    await("LTE cycle $cycle: VPN traffic") { connected() && TunnelProbe.check(context) }
                    report("LTE_TRAFFIC,$cycle")
                    await("LTE cycle $cycle: Wi-Fi restored") { underlying(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                    await("LTE cycle $cycle: Wi-Fi VPN traffic") { connected() && TunnelProbe.check(context) }
                    report("LTE_WIFI_RECOVERED,$cycle")
                }
                await("All networks removed") { cm.allNetworks.none { n ->
                    cm.getNetworkCapabilities(n)?.let { it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) && !it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) } == true
                } }
                assertFalse("HTTPS must fail without underlying network", TunnelProbe.check(context))
                report("OFFLINE_CONFIRMED")
                await("Network restored") { underlying(android.net.NetworkCapabilities.TRANSPORT_WIFI) }
                await("VPN after complete outage") { connected() && TunnelProbe.check(context) }
                report("NETWORK_RECOVERED")
                for (minutes in listOf(30, 60)) {
                    val baseline = remoteResources()
                    val start = SystemClock.elapsedRealtime()
                    val samples = mutableListOf<List<Long>>()
                    var probes = 0
                    while (SystemClock.elapsedRealtime() - start < minutes * 60000L) {
                        val tick = SystemClock.elapsedRealtime()
                        assertTrue("VPN disconnected during soak", connected())
                        assertTrue("HTTPS failed during soak", TunnelProbe.check(context))
                        probes++
                        if (probes % 6 == 1) {
                            val current = remoteResources()
                            assertEquals("TUN changed during soak", baseline[1], current[1])
                            samples.add(current)
                            report("SOAK_SAMPLE,$minutes,$probes,$current")
                        }
                        SystemClock.sleep((5000L - (SystemClock.elapsedRealtime() - tick)).coerceAtLeast(0L))
                    }
                    assertTrue("Insufficient HTTPS probes", probes >= minutes * 10)
                    assertTrue("Insufficient resource samples", samples.size >= minutes)
                    val warm = samples.take(5)
                    val tail = samples.takeLast(5)
                    val limits = listOf(8L, 0L, 8L, 8192L, 16384L, 32768L)
                    for (i in limits.indices) assertTrue("Resource growth metric $i: $samples", tail.maxOf { it[i] } <= warm.maxOf { it[i] } + limits[i])
                    report("SOAK_COMPLETE,$minutes,$probes")
                    resourceOwners("soak_$minutes")
                }
            }
        } finally {
            closeRemote()
            context.startService(Intent(context, SeyroVpnService::class.java).setAction(SeyroVpnService.STOP))
            await("STOP", 45000) { vpnPid().isEmpty() }
        }
        val owner = checkNotNull(finalIdentity)
        val finalExit = preExit(owner.getInt("pid"), owner.getLong("processStartedAt"))
        val exitLimits = listOf(8L, 0L, 8L, 8192L, 16384L, 32768L)
        for (i in exitLimits.indices) assertTrue("Final VPN pre-exit growth metric $i", finalExit[i] <= remoteStops.first()[i] + exitLimits[i])
        assertEquals("TUN retained after STOP", 0L, resources()[1])
        val stopped = mutableListOf<List<Long>>()
        repeat(5) {
            Runtime.getRuntime().gc()
            SystemClock.sleep(2000)
            val current = resources()
            stopped.add(current)
            report("STOP_SAMPLE,$it,$current")
            resourceOwners("stopped_$it")
            assertEquals("TUN retained after STOP", 0L, current[1])
        }
        val limits = listOf(8L, 0L, 8L, 8192L, 16384L, 32768L)
        for (i in limits.indices) assertTrue("Post-STOP resource growth metric $i: baseline=$idleBaseline stopped=$stopped", stopped.takeLast(3).maxOf { it[i] } <= idleBaseline[i] + limits[i])
        for (i in limits.indices) assertTrue("Post-STOP warm growth metric $i: baseline=$warmBaseline stopped=$stopped", stopped.takeLast(3).maxOf { it[i] } <= warmBaseline[i] + limits[i])
        assertTrue("Post-STOP sockets retained", (ResourceSnapshots.sockets().values.toSet() - coldSockets).isEmpty())
        report("STOPPED")
    }
}
