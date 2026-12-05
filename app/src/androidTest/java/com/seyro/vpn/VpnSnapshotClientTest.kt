package com.seyro.vpn

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class VpnSnapshotClientTest {
    @Test fun attachStopAndReattach() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val client = VpnSnapshotClient(instrumentation.targetContext)
        fun awaitSnapshot() {
            val deadline = SystemClock.elapsedRealtime() + 10000
            while (client.snapshots.value == null && SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(50)
            }
            assertNotNull("IPC snapshot missing", client.snapshots.value)
        }
        try {
            instrumentation.runOnMainSync { client.start(); client.start() }
            awaitSnapshot()
            instrumentation.runOnMainSync { client.stop(); client.stop() }
            assertNull(client.snapshots.value)
            SystemClock.sleep(1200)
            assertNull("Detached client published a snapshot", client.snapshots.value)
            instrumentation.runOnMainSync { client.start() }
            awaitSnapshot()
        } finally {
            instrumentation.runOnMainSync { client.stop() }
        }
        assertNull(client.snapshots.value)
    }
}
