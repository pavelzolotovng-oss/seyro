package com.seyro.vpn

import org.junit.Assert.*
import org.junit.Test

class CoreLifecycleTest {
    private class Fixture {
        var running = false
        var stopping = false
        var failStop = false
        val calls = mutableListOf<String>()
        val core = CoreLifecycle({ running }, {
            calls.add("stop")
            if (!failStop) running = false
        }, { calls.add(it); running = true }, { stopping })
    }

    @Test fun restartStopsBeforeStarting() {
        val f = Fixture()
        f.core.start("first")
        assertTrue(f.core.restart("second"))
        assertEquals(listOf("first", "stop", "second"), f.calls)
    }

    @Test fun stopIsIdempotent() {
        val f = Fixture()
        f.core.start("first")
        f.core.stop()
        f.core.stop()
        assertEquals(listOf("first", "stop"), f.calls)
    }

    @Test fun cancellationPreventsRestart() {
        val f = Fixture()
        f.core.start("first")
        f.stopping = true
        assertFalse(f.core.restart("second"))
        assertFalse(f.running)
    }

    @Test fun failedStopPreventsRestart() {
        val f = Fixture()
        f.core.start("first")
        f.failStop = true
        try { f.core.restart("second"); fail("Expected failure") }
        catch (_: IllegalStateException) {}
        assertEquals(listOf("first", "stop"), f.calls)
    }
    @Test fun silentNativeStartFailureIsRejected() {
        val core = CoreLifecycle({ false }, {}, {}, { false })
        try { core.start("config"); fail("Expected failed start") }
        catch (_: IllegalStateException) {}
    }

    @Test fun duplicateStartIsRejected() {
        val f = Fixture()
        f.core.start("first")
        try { f.core.start("second"); fail("Expected duplicate rejection") }
        catch (_: IllegalStateException) {}
        assertEquals(listOf("first"), f.calls)
    }
}
