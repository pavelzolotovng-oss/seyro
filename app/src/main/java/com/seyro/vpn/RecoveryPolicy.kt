package com.seyro.vpn

class RecoveryPolicy {
    private var failures = 0
    private var lastRecovery: Long? = null
    fun resetFailures() { failures = 0 }
    fun shouldRetry(reachable: Boolean, enabled: Boolean, stopping: Boolean, now: Long): Boolean {
        if (reachable) { resetFailures(); return false }
        if (stopping || !enabled) return false
        failures = (failures + 1).coerceAtMost(2)
        if (failures < 2 || lastRecovery?.let { now - it < 120000 } == true) return false
        lastRecovery = now
        return true
    }
}
