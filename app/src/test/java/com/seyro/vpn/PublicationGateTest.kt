package com.seyro.vpn

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.Executors

class PublicationGateTest {
    @Test fun oldOwnerCannotPublishAfterReplacement() {
        val gate = PublicationGate<Any>()
        val old = Any()
        val next = Any()
        var value = 0
        gate.activate(old)
        gate.publish(old) { value = 1 }
        assertSame(old, gate.clear { value = 0 })
        gate.activate(next)
        gate.publish(old) { value = 2 }
        assertEquals(0, value)
        gate.publish(next) { value = 3 }
        assertEquals(3, value)
    }

    @Test fun concurrentClearAlwaysWinsOverOldPublication() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            repeat(100) {
                val gate = PublicationGate<Any>()
                val owner = Any()
                gate.activate(owner)
                val start = CountDownLatch(1)
                var value = 0
                val publish = pool.submit { start.await(); gate.publish(owner) { value = 1 } }
                val clear = pool.submit { start.await(); gate.clear { value = 0 } }
                start.countDown()
                publish.get(2, TimeUnit.SECONDS)
                clear.get(2, TimeUnit.SECONDS)
                assertEquals(0, value)
            }
        } finally { pool.shutdownNow() }
    }
}
