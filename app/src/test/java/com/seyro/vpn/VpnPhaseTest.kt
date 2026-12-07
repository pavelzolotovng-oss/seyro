package com.seyro.vpn

import org.junit.Assert.*
import org.junit.Test

class VpnPhaseTest {
    @Test fun duplicateStartRejected() {
        assertTrue(VpnPhase.DISCONNECTED.allows(VpnPhase.CONNECTING))
        assertFalse(VpnPhase.CONNECTING.allows(VpnPhase.CONNECTING))
        assertFalse(VpnPhase.CONNECTED.allows(VpnPhase.CONNECTING))
    }
    @Test fun switchOnlyWhenActive() {
        assertTrue(VpnPhase.CONNECTED.allows(VpnPhase.SWITCHING))
        assertTrue(VpnPhase.UNREACHABLE.allows(VpnPhase.SWITCHING))
        assertFalse(VpnPhase.SWITCHING.allows(VpnPhase.SWITCHING))
        assertFalse(VpnPhase.CONNECTING.allows(VpnPhase.SWITCHING))
    }
    @Test fun stopRejectsLateResults() {
        for (next in listOf(VpnPhase.CONNECTED, VpnPhase.UNREACHABLE, VpnPhase.CORE_STARTED, VpnPhase.SWITCHING, VpnPhase.CONNECTING, VpnPhase.STOPPING)) {
            assertFalse(VpnPhase.STOPPING.allows(next))
        }
        assertTrue(VpnPhase.STOPPING.allows(VpnPhase.DISCONNECTED))
    }
    @Test fun stopCleanupFailureIsReported() {
        assertTrue(VpnPhase.STOPPING.allows(VpnPhase.ERROR))
        assertFalse(VpnPhase.DISCONNECTED.allows(VpnPhase.ERROR))
        assertFalse(VpnPhase.ERROR.allows(VpnPhase.CONNECTED))
        assertFalse(VpnPhase.ERROR.allows(VpnPhase.DISCONNECTED))
    }
    @Test fun startupAndRecoveryTransitions() {
        assertTrue(VpnPhase.CONNECTING.allows(VpnPhase.CORE_STARTED))
        assertTrue(VpnPhase.CORE_STARTED.allows(VpnPhase.CONNECTED))
        assertTrue(VpnPhase.CONNECTED.allows(VpnPhase.UNREACHABLE))
        assertTrue(VpnPhase.UNREACHABLE.allows(VpnPhase.CONNECTED))
        assertTrue(VpnPhase.SWITCHING.allows(VpnPhase.CONNECTED))
    }
}
