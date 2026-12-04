package com.seyro.vpn

/** Local IPC client guard. A disconnected process cannot publish stale snapshots. */
internal class VpnProcessEpoch {
    private var generation = 0L
    private var active = false
    private var sequence = -1L
    @Synchronized fun attach(): Long {
        generation++
        active = true
        sequence = -1L
        return generation
    }
    @Synchronized fun detach(epoch: Long): Boolean {
        if (!active || epoch != generation) return false
        active = false
        return true
    }
    @Synchronized fun accept(epoch: Long, revision: Long): Boolean {
        if (!active || epoch != generation || revision <= sequence) return false
        sequence = revision
        return true
    }
}
