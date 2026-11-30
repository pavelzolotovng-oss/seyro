package com.seyro.vpn

import org.junit.Test
import org.junit.Assert.*

class ResourceOrderTest {
    @Test fun nativeStopPrecedesDescriptorRelease() {
        val events = mutableListOf<String>()
        var running = true
        val lifecycle = CoreLifecycle({ running }, { events.add("native"); running = false }, {}, { false })
        val cleanup = CleanupOnce()
        repeat(2) {
            cleanup.run {
                lifecycle.stop()
                events.add("descriptor")
            }
        }
        assertEquals(listOf("native", "descriptor"), events)
    }

    @Test fun failedNativeStopDoesNotReleaseDescriptor() {
        val lifecycle = CoreLifecycle({ true }, {}, {}, { false })
        var released = false
        val result = runCatching {
            lifecycle.stop()
            released = true
        }
        assertTrue(result.isFailure)
        assertFalse(released)
    }
}
