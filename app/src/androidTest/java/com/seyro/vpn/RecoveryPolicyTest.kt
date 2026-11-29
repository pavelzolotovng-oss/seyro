package com.seyro.vpn
import org.junit.Assert.*
import org.junit.Test

class RecoveryPolicyTest {
    @Test fun twoFailures() {
        val p = RecoveryPolicy()
        assertFalse(p.shouldRetry(false,true,false,0))
        assertTrue(p.shouldRetry(false,true,false,1))
    }
    @Test fun cooldown() {
        val p = RecoveryPolicy()
        p.shouldRetry(false,true,false,0)
        assertTrue(p.shouldRetry(false,true,false,1))
        assertFalse(p.shouldRetry(false,true,false,120000))
        assertTrue(p.shouldRetry(false,true,false,120001))
    }
    @Test fun successResetsFailures() {
        val p = RecoveryPolicy()
        p.shouldRetry(false,true,false,0)
        assertFalse(p.shouldRetry(true,true,false,1))
        assertFalse(p.shouldRetry(false,true,false,2))
        assertTrue(p.shouldRetry(false,true,false,3))
    }
    @Test fun disabledOrStopped() {
        val p = RecoveryPolicy()
        repeat(4) {
            assertFalse(p.shouldRetry(false,false,false,it.toLong()))
            assertFalse(p.shouldRetry(false,true,true,it.toLong()))
        }
        assertFalse(p.shouldRetry(false,true,false,10))
    }
}
