package com.seyro.vpn

import org.junit.Assert.*
import org.junit.Test

class NativeOwnerTest {
    @Test fun fiftyCyclesRegisterOnlyOnce() {
        val gate = NativeOwner<Any>()
        var registrations = 0
        var cleanups = 0
        repeat(50) {
            val owner = Any()
            gate.acquire(owner) { registrations++ }
            assertSame(owner, gate.withOwner<Any?>(null) { it })
            gate.release(owner) { cleanups++ }
            assertNull(gate.withOwner<Any?>(null) { it })
        }
        assertEquals(1, registrations)
        assertEquals(50, cleanups)
    }

    @Test fun staleReleaseCannotClearReplacement() {
        val gate = NativeOwner<Any>()
        val old = Any()
        val next = Any()
        gate.acquire(old) {}
        gate.release(old) {}
        gate.acquire(next) { fail("Duplicate registration") }
        gate.release(old) { fail("Stale cleanup") }
        assertSame(next, gate.withOwner<Any?>(null) { it })
    }

    @Test fun cleanupFailureClearsOwner() {
        val gate = NativeOwner<Any>()
        val owner = Any()
        gate.acquire(owner) {}
        assertTrue(runCatching { gate.release(owner) { error("cleanup") } }.isFailure)
        assertNull(gate.withOwner<Any?>(null) { it })
    }

    @Test fun registrationFailureClearsOwnerAndAllowsRetry() {
        val gate = NativeOwner<Any>()
        assertTrue(runCatching { gate.acquire(Any()) { error("register") } }.isFailure)
        assertNull(gate.withOwner<Any?>(null) { it })
        val next = Any()
        gate.acquire(next) {}
        assertSame(next, gate.withOwner<Any?>(null) { it })
    }

    @Test fun overlappingOwnersRejected() {
        val gate = NativeOwner<Any>()
        val owner = Any()
        gate.acquire(owner) {}
        assertTrue(runCatching { gate.acquire(Any()) {} }.isFailure)
        assertSame(owner, gate.withOwner<Any?>(null) { it })
    }
}
