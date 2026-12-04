package com.seyro.vpn.account

/** Reject responses from requests belonging to a previous login session. */
class SessionEpoch {
    private var epoch = 0L
    @Synchronized fun capture(): Long = epoch
    @Synchronized fun invalidate() { epoch++ }
    @Synchronized fun applyIfCurrent(captured: Long, apply: () -> Unit): Boolean {
        if (captured != epoch) return false
        apply()
        return true
    }
}
