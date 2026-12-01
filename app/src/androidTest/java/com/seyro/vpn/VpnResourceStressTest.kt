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
        try {
            repeat(50) { index ->
                ResourceSnapshots.report("VPN", index, "before", ResourceSnapshots.sockets())
                command(SeyroVpnService.START)
                await("START " + index) { SeyroVpnService.state.value == "Подключено" && XrayEngine.running() }
                val started = sample()
                assertTrue("TUN descriptor missing", started.tun > 0)
                android.util.Log.i("SeyroResourceTest", "START " + index + ": " + started)
                ResourceSnapshots.report("VPN", index, "start", ResourceSnapshots.sockets())
                command(SeyroVpnService.SWITCH, 1400)
                await("SWITCH accepted " + index) { SeyroVpnService.state.value == "Переключение сервера…" }
                await("SWITCH " + index) { SeyroVpnService.state.value == "Подключено" && XrayEngine.running() }
                android.util.Log.i("SeyroResourceTest", "SWITCH " + index + ": " + sample())
                ResourceSnapshots.report("VPN", index, "switch", ResourceSnapshots.sockets())
                command(SeyroVpnService.STOP)
                await("STOP " + index) { SeyroVpnService.state.value == "Не подключено" && !XrayEngine.running() }
                val stopped = idle()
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
        } finally {
            if (SeyroVpnService.state.value != "Не подключено") command(SeyroVpnService.STOP)
        }
    }
}
