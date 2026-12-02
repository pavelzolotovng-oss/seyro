package com.seyro.vpn

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransportRecoveryTest {
    private fun config(type: String) = """{"outbounds":[{"streamSettings":{"network":"$type"}}],"dns":{"servers":["1.1.1.1"]},"routing":{"rules":[{"ip":["geoip:ru"],"outboundTag":"direct"}]},"inbounds":[{"protocol":"tun"}],"env":{"asset":"test"},"api":{"tag":"stats"}}"""
    private fun transport(value: String) = JSONObject(value).getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings").getString("network")

    @Test fun repeatedRecoveryAfterFailures() {
        var running = true
        val starts = mutableListOf<String>()
        val lifecycle = CoreLifecycle({running},{running=false},{starts.add(it);running=true},{false})
        val plan = TransportRecovery(config("tcp"),config("xhttp"))
        val policy = RecoveryPolicy()
        for (now in listOf(0L,120001L)) {
            policy.resetFailures()
            assertFalse(policy.shouldRetry(false,true,false,now))
            assertTrue(policy.shouldRetry(false,true,false,now+1))
            assertTrue(plan.restart(lifecycle){false})
            assertFalse(policy.shouldRetry(true,true,false,now+2))
        }
        assertEquals(listOf("xhttp","tcp"),starts.map(::transport))
    }

    @Test fun stopDuringNativeShutdown() {
        var running = true
        var stopping = false
        val lifecycle = CoreLifecycle({running},{running=false;stopping=true},{fail("Started after STOP")},{stopping})
        val plan = TransportRecovery(config("tcp"),config("xhttp"))
        assertFalse(plan.restart(lifecycle){stopping})
        assertFalse(running)
        assertEquals("tcp",transport(plan.active))
    }

    @Test fun preservesRuntimeDnsAndRouting() {
        var running = true
        val primary = config("tcp")
        val backup = JSONObject(config("xhttp")).put("dns",JSONObject("""{"servers":["8.8.8.8"]}""")).put("routing",JSONObject()).toString()
        val plan = TransportRecovery(primary,backup)
        val lifecycle = CoreLifecycle({running},{running=false},{running=true},{false})
        assertTrue(plan.restart(lifecycle){false})
        val original = JSONObject(primary)
        val actual = JSONObject(plan.active)
        for (key in listOf("dns","routing","inbounds","api","env")) {
            assertEquals(original.getJSONObjectOrArrayString(key),actual.getJSONObjectOrArrayString(key))
        }
        assertEquals("xhttp",transport(plan.active))
    }
    private fun JSONObject.getJSONObjectOrArrayString(key: String) = get(key).toString()
}
