package com.seyro.vpn

import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CommandGateTest {
    private class Session(initial: VpnPhase) {
        val gate = CommandGate()
        var phase = initial
        val queue = mutableListOf<String>()
        fun move(next: VpnPhase): Boolean {
            if (!phase.allows(next)) return false
            phase = next
            return true
        }
        fun start() = gate.admit({ move(VpnPhase.CONNECTING) }) { queue.add("START") }
        fun switch() = gate.admit({ move(VpnPhase.SWITCHING) }) { queue.add("SWITCH") }
        fun stop() = gate.stop({ move(VpnPhase.STOPPING) }) { queue.add("STOP") }
        fun destroy() = gate.destroy { queue.add("DESTROY") }
    }
    private fun race(a: () -> Unit, b: () -> Unit) {
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val x = pool.submit { ready.countDown(); start.await(); a() }
            val y = pool.submit { ready.countDown(); start.await(); b() }
            assertTrue(ready.await(2, TimeUnit.SECONDS))
            start.countDown()
            x.get(2, TimeUnit.SECONDS)
            y.get(2, TimeUnit.SECONDS)
        } finally { pool.shutdownNow() }
    }
    @Test fun duplicateStart() = repeat(100) {
        val s = Session(VpnPhase.DISCONNECTED)
        race({ s.start() }, { s.start() })
        assertEquals(listOf("START"), s.queue)
    }
    @Test fun startStop() = repeat(100) {
        val s = Session(VpnPhase.DISCONNECTED)
        race({ s.start() }, { s.stop() })
        assertTrue(s.queue == listOf("STOP") || s.queue == listOf("START", "STOP"))
        assertFalse(s.start())
    }
    @Test fun duplicateSwitch() = repeat(100) {
        val s = Session(VpnPhase.CONNECTED)
        race({ s.switch() }, { s.switch() })
        assertEquals(listOf("SWITCH"), s.queue)
    }
    @Test fun switchStop() = repeat(100) {
        val s = Session(VpnPhase.CONNECTED)
        race({ s.switch() }, { s.stop() })
        assertTrue(s.queue == listOf("STOP") || s.queue == listOf("SWITCH", "STOP"))
        assertFalse(s.switch())
    }
    @Test fun stopDestroy() = repeat(100) {
        val s = Session(VpnPhase.CONNECTED)
        race({ s.stop() }, { s.destroy() })
        assertTrue(s.queue == listOf("DESTROY") || s.queue == listOf("STOP", "DESTROY"))
        assertFalse(s.destroy())
        assertFalse(s.start())
        assertFalse(s.switch())
        assertFalse(s.stop())
    }
}
