package com.seyro.vpn

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NativeResourceTest {
    private val config = """{"log":{"loglevel":"warning"},"inbounds":[],"outbounds":[{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[]}}"""
    private fun sockets(): Set<String> = checkNotNull(File("/proc/self/fd").listFiles())
        .mapNotNull { runCatching { android.system.Os.readlink(it.path) }.getOrNull() }
        .filter { it.startsWith("socket:[") }.toSet()

    @Test fun isolateNativeLifecycle() {
        assertFalse(XrayEngine.running())
        val validation = mutableListOf<Int>()
        val lifecycle = mutableListOf<Int>()
        repeat(50) { index ->
            val before = sockets()
            XrayEngine.validate(config)
            val validated = sockets()
            XrayEngine.start(config)
            val started = sockets()
            try {
                assertTrue(XrayEngine.running())
            } finally {
                XrayEngine.stop()
            }
            assertFalse(XrayEngine.running())
            SystemClock.sleep(100)
            val stopped = sockets()
            validation.add(validated.size - before.size)
            lifecycle.add(stopped.size)
            val report = "SEYRO_NATIVE,${index + 1},before=${before.size},validate=${validated.size},start=${started.size},stop=${stopped.size},newValidation=${validated - before},retained=${stopped - before}"
            android.util.Log.i("SeyroNativeTest", report)
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", "\n$report\n")
            })
        }
        assertTrue("Native validation socket growth: $validation", validation.drop(5).sum() <= 8)
        assertTrue("Native lifecycle socket growth: $lifecycle", lifecycle.takeLast(5).maxOrNull()!! <= lifecycle.subList(4, 10).maxOrNull()!! + 8)
    }
}
