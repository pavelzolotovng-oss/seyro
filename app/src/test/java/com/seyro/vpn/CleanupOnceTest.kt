package com.seyro.vpn

import org.junit.Assert.*
import org.junit.Test

class CleanupOnceTest {
    @Test fun repeatedCleanupRunsOnlyOnce() {
        val guard = CleanupOnce()
        var calls = 0
        repeat(3) { guard.run { calls++ } }
        assertEquals(1, calls)
    }

    @Test fun failedCleanupCanBeRetried() {
        val guard = CleanupOnce()
        var calls = 0
        try {
            guard.run { calls++; error("cleanup failed") }
            fail("Expected failure")
        } catch (_: IllegalStateException) {}
        guard.run { calls++ }
        guard.run { calls++ }
        assertEquals(2, calls)
    }
}
