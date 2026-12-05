package com.seyro.vpn

import org.junit.Assert.*
import org.junit.Test

class PhysicalNetworkRecoveryTest {
    @Test fun handoverAllowsEarlyRecoveryButDuplicateDoesNot() {
        val p = RecoveryPolicy()
        p.observeNetwork(1)
        assertFalse(p.shouldRetry(false, true, false, 0))
        assertTrue(p.shouldRetry(false, true, false, 1000))
        p.observeNetwork(2)
        assertFalse(p.shouldRetry(false, true, false, 15999))
        assertTrue(p.shouldRetry(false, true, false, 16000))
        p.observeNetwork(2)
        assertFalse(p.shouldRetry(false, true, false, 32000))
        assertFalse(p.shouldRetry(false, true, false, 135999))
        assertTrue(p.shouldRetry(false, true, false, 136000))
    }
    @Test fun unknownNetworkDoesNotGrantEarlyRecovery() {
        val p = RecoveryPolicy()
        p.observeNetwork(1)
        assertFalse(p.shouldRetry(false, true, false, 0))
        assertTrue(p.shouldRetry(false, true, false, 1))
        p.observeNetwork(null)
        p.observeNetwork(1)
        assertFalse(p.shouldRetry(false, true, false, 20000))
    }
    @Test fun stopDisabledAndHealthyConnectionDoNotRestart() {
        val p = RecoveryPolicy()
        p.observeNetwork(1)
        p.observeNetwork(2)
        assertFalse(p.shouldRetry(false, true, true, 0))
        assertFalse(p.shouldRetry(false, false, false, 1))
        assertFalse(p.shouldRetry(true, true, false, 2))
        assertFalse(p.shouldRetry(false, true, false, 3))
    }
}
