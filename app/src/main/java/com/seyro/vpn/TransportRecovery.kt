package com.seyro.vpn

import org.json.JSONObject

/** Worker-owned recovery state. Preserve Android tunnel DNS and runtime environment. */
internal class TransportRecovery(var active: String, var alternate: String?) {
    fun restart(lifecycle: CoreLifecycle, cancelled: () -> Boolean): Boolean {
        if (cancelled()) return false
        val previous = active
        val backup = alternate
        val next = if (backup == null) previous else {
            val current = JSONObject(previous)
            val replacement = JSONObject(backup)
            for (key in listOf("env", "api", "stats", "policy", "dns", "routing", "inbounds")) {
                if (current.has(key)) replacement.put(key, current.get(key))
                else replacement.remove(key)
            }
            replacement.toString()
        }
        if (cancelled() || !lifecycle.restart(next)) return false
        active = next
        if (backup != null) alternate = previous
        return !cancelled()
    }
}
