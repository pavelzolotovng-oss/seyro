package com.seyro.vpn

class RecoveryPolicy {
    private var failures = 0
    private var lastRecovery: Long? = null
    private var network: Long? = null
    private var changed = false
    fun resetFailures() { failures = 0; changed = false }
    fun observeNetwork(identity: Long?) {
        if (identity == null) return
        val previous = network
        network = identity
        if (previous != null && previous != identity) {
            failures = 0
            changed = true
        }
    }
    fun shouldRetry(reachable: Boolean, enabled: Boolean, stopping: Boolean, now: Long): Boolean {
        if (reachable) { resetFailures(); return false }
        if (stopping || !enabled) return false
        failures = (failures + 1).coerceAtMost(2)
        val elapsed = lastRecovery?.let { now - it }
        if (changed) {
            if (elapsed != null && elapsed < 15000) return false
        } else if (failures < 2 || elapsed?.let { it < 120000 } == true) return false
        changed = false
        lastRecovery = now
        return true
    }
}
