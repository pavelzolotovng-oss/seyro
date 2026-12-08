package com.seyro.vpn

import android.content.Intent
import android.net.VpnService
import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class VpnResourceStressTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private data class Sample(val fd: Int, val tun: Int, val threads: Int, val javaKb: Long, val nativeKb: Long, val nativePssKb: Int, val totalPssKb: Int)
    private fun sample(): Sample {
        val files = checkNotNull(File("/proc/self/fd").listFiles())
        val tun = files.count {
            runCatching { android.system.Os.readlink(it.path).substringAfterLast('/') == "tun" }.getOrDefault(false)
        }
        val runtime = Runtime.getRuntime()
        val memory = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
        return Sample(files.size, tun, checkNotNull(File("/proc/self/task").list()).size,
            (runtime.totalMemory() - runtime.freeMemory()) / 1024, Debug.getNativeHeapAllocatedSize() / 1024, memory.nativePss, memory.totalPss)
    }
    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 45000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(20)
        }
        dumpResources("TIMEOUT " + label)
        fail("Timeout: " + label + "; phase=" + SeyroVpnService.state.value + "; resources=" + sample())
    }
    private fun config(mtu: Int): String = """{"log":{"loglevel":"warning"},"inbounds":[{"tag":"tun","protocol":"tun","settings":{"name":"seyro","MTU":$mtu}}],"outbounds":[{"tag":"proxy","protocol":"freedom"},{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[]}}"""
    private fun command(action: String, mtu: Int = 1500) {
        val intent = Intent(context, SeyroVpnService::class.java).setAction(action)
            .putExtra(SeyroVpnService.CONFIG, config(mtu))
            .putExtra(SeyroVpnService.MTU, 1500)
            .putExtra(SeyroVpnService.RECONNECT, false)
        if (action == SeyroVpnService.START) context.startForegroundService(intent)
        else context.startService(intent)
    }
    private val endpoints = java.util.concurrent.LinkedBlockingQueue<android.os.IBinder>()
    private val replies = java.util.concurrent.LinkedBlockingQueue<android.os.Bundle>()
    private val receiver = android.os.Messenger(android.os.Handler(android.os.Looper.getMainLooper()) { message ->
        if (message.what == VpnSnapshotBridge.RESOURCES &&
            message.sendingUid == context.applicationInfo.uid) replies.offer(message.data)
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
    private fun remoteSample(): android.os.Bundle {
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
            checkNotNull(endpoint).send(android.os.Message.obtain(null, VpnSnapshotBridge.READ).apply {
                arg1 = VpnSnapshotBridge.RESOURCE_REPORT
                replyTo = receiver
            })
            return checkNotNull(replies.poll(5, java.util.concurrent.TimeUnit.SECONDS))
        } catch (failure: Exception) {
            closeRemote()
            throw failure
        }
    }

    private fun vpnPid(): Int? {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val output = automation.executeShellCommand("pidof " + context.packageName + ":vpn")
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use {
            it.readText().trim().takeIf { value -> value.isNotEmpty() }?.toInt()
        }
    }

    private fun remoteResources(data: android.os.Bundle): Sample {
        assertTrue(data.getInt("pid") > 0)
        assertNotEquals(android.os.Process.myPid(), data.getInt("pid"))
        val result = Sample(data.getInt("fd", -1), data.getInt("tun", -1),
            data.getInt("threads", -1), data.getLong("javaKiB", -1),
            data.getLong("nativeKiB", -1), data.getInt("nativePssKiB", -1),
            data.getInt("pssKiB", -1))
        assertTrue("Invalid remote metrics: $result", result.fd > 0 && result.tun >= 0 &&
            result.threads > 0 && result.javaKb >= 0 && result.nativeKb >= 0 &&
            result.nativePssKb >= 0 && result.totalPssKb > 0)
        return result
    }
    private fun settled() = SeyroVpnService.state.value in listOf("Подключено", "VPN: нет ответа")
    private fun dumpResources(label: String) {
        File("/proc/self/fd").listFiles()?.sortedBy { it.name.toIntOrNull() ?: -1 }?.forEach {
            val target = runCatching { android.system.Os.readlink(it.path) }.getOrDefault("closed")
            android.util.Log.i("SeyroResourceTest", "$label FD ${it.name}: $target")
        }
        if (label == "STOP 0" || label == "STOP 49" || label.startsWith("TIMEOUT")) {
            Thread.getAllStackTraces().forEach { (thread, trace) ->
                android.util.Log.i("SeyroResourceTest", "$label JAVA THREAD ${thread.name}: ${trace.take(16).joinToString(" <- ")}")
            }
        }
        File("/proc/self/task").listFiles()?.forEach {
            val name = runCatching { File(it, "comm").readText().trim() }.getOrDefault("closed")
            android.util.Log.i("SeyroResourceTest", "$label THREAD ${it.name}: $name")
        }
    }
    private fun idle(): Sample {
        Runtime.getRuntime().gc()
        SystemClock.sleep(1000)
        return sample()
    }
    @Test fun fiftyLifecycleCycles() {
        assertNull("VPN permission must be granted by emulator setup", VpnService.prepare(context))
        val samples = mutableListOf<Sample>()
        val starts = mutableListOf<Sample>()
        val switches = mutableListOf<Sample>()
        val exits = mutableListOf<List<Long>>()
        try {
            repeat(50) { index ->
                ResourceSnapshots.report("VPN", index, "before", ResourceSnapshots.sockets())
                command(SeyroVpnService.START)
                var connected: android.os.Bundle? = null
                await("START " + index) {
                    connected = runCatching { remoteSample() }.getOrNull()
                    connected?.getString("phase") == "Подключено" && connected?.getBoolean("running") == true
                }
                val startData = checkNotNull(connected)
                val pid = startData.getInt("pid")
                assertEquals(pid, vpnPid())
                val started = remoteResources(startData)
                starts.add(started)
                assertTrue("TUN descriptor missing", started.tun > 0)
                android.util.Log.i("SeyroResourceTest", "START " + index + ": " + started)
                ResourceSnapshots.report("VPN", index, "start", ResourceSnapshots.sockets())
                command(SeyroVpnService.SWITCH, 1400)
                await("SWITCH accepted " + index) {
                    runCatching { remoteSample().getString("phase") }.getOrNull() == "Переключение сервера…"
                }
                await("SWITCH " + index) {
                    val data = runCatching { remoteSample() }.getOrNull()
                    data?.getString("phase") == "Подключено" && data.getBoolean("running")
                }
                val switched = remoteSample()
                assertEquals(pid, switched.getInt("pid"))
                assertTrue(remoteResources(switched).tun > 0)
                switches.add(remoteResources(switched))
                android.util.Log.i("SeyroResourceTest", "SWITCH " + index + ": " + remoteResources(switched))
                ResourceSnapshots.report("VPN", index, "switch", ResourceSnapshots.sockets())
                closeRemote()
                command(SeyroVpnService.STOP)
                await("STOP " + index) { vpnPid() == null }
                assertNull("VPN PID retained after STOP", vpnPid())
                val exit = org.json.JSONObject(File(context.filesDir, "vpn-pre-exit.json").readText())
                assertEquals(pid, exit.getInt("pid"))
                assertEquals(startData.getLong("processStartedAt"), exit.getLong("processStartedAt"))
                assertEquals("Remote TUN retained", 0, exit.getInt("tun"))
                val metrics = listOf("fd", "threads", "javaKiB", "nativeKiB", "pssKiB").map { exit.getLong(it) }
                assertTrue("Invalid pre-exit metrics", metrics.all { it >= 0 } && metrics[0] > 0 && metrics[1] > 0)
                exits.add(metrics)
                InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                    putString("stream", "\nSEYRO_VPN_PRE_EXIT,$index,$metrics\n")
                })
                val stopped = idle()
                assertNull("VPN process recreated after STOP", vpnPid())
                assertEquals("TUN leak at cycle " + index, 0, stopped.tun)
                samples.add(stopped)
                ResourceSnapshots.report("VPN", index, "stop", ResourceSnapshots.sockets())
                dumpResources("STOP " + index)
                InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                    putString("stream", "\nSEYRO_RESOURCE," + (index + 1) + "," + started + "," + stopped + "\n")
                })
            }
            val warm = samples.subList(4, 10)
            val tail = samples.takeLast(5)
            assertTrue("FD growth", tail.maxOf { it.fd } <= warm.maxOf { it.fd } + 8)
            assertTrue("Thread growth", tail.maxOf { it.threads } <= warm.maxOf { it.threads } + 8)
            assertTrue("Java heap growth", tail.maxOf { it.javaKb } <= warm.maxOf { it.javaKb } + 8192)
            assertTrue("Total PSS growth", tail.maxOf { it.totalPssKb } <= warm.maxOf { it.totalPssKb } + 32768)
            assertTrue("Native allocator growth", tail.maxOf { it.nativeKb } <= warm.maxOf { it.nativeKb } + 16384)
            for ((stage, values) in listOf("START" to starts, "SWITCH" to switches)) {
                val baseline = values.subList(4, 10)
                val last = values.takeLast(5)
                assertTrue("$stage VPN FD growth", last.maxOf { it.fd } <= baseline.maxOf { it.fd } + 8)
                assertTrue("$stage VPN thread growth", last.maxOf { it.threads } <= baseline.maxOf { it.threads } + 8)
                assertTrue("$stage VPN Java growth", last.maxOf { it.javaKb } <= baseline.maxOf { it.javaKb } + 8192)
                assertTrue("$stage VPN native growth", last.maxOf { it.nativeKb } <= baseline.maxOf { it.nativeKb } + 16384)
                assertTrue("$stage VPN PSS growth", last.maxOf { it.totalPssKb } <= baseline.maxOf { it.totalPssKb } + 32768)
            }
            val limits = listOf(8L, 8L, 8192L, 16384L, 32768L)
            for (i in limits.indices) assertTrue("VPN pre-exit growth metric $i",
                exits.takeLast(5).maxOf { it[i] } <= exits.subList(4, 10).maxOf { it[i] } + limits[i])
        } finally {
            closeRemote()
            if (vpnPid() != null) command(SeyroVpnService.STOP)
        }
    }
}
