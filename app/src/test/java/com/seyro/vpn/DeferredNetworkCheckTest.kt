package com.seyro.vpn

import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

class DeferredNetworkCheckTest {
    @Test fun clearRemovesQueuedCheck() {
        val worker = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
        try {
            val checks = DeferredNetworkCheck(worker, 60000)
            val owner = Any()
            checks.activate(owner)
            checks.schedule(owner) { error("Cancelled task executed") }
            checks.schedule(owner) { error("Duplicate task executed") }
            assertEquals(1, worker.queue.size)
            checks.clear()
            assertTrue(worker.queue.isEmpty())
        } finally { worker.shutdownNow() }
    }

    @Test fun replacementRejectsOldCallback() {
        val worker = ScheduledThreadPoolExecutor(1)
        try {
            val checks = DeferredNetworkCheck(worker, 0)
            val old = Any()
            val next = Any()
            checks.activate(old)
            checks.activate(next)
            var count = 0
            checks.schedule(old) { count += 100 }
            checks.schedule(next) { count++ }
            worker.submit {}.get(2, TimeUnit.SECONDS)
            assertEquals(1, count)
        } finally { worker.shutdownNow() }
    }
}
