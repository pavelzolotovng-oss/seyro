package com.seyro.vpn

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class ProbeCancellationTest {
    private class Connection : HttpURLConnection(URL("https://example.com")) {
        val closed = AtomicInteger()
        override fun disconnect() { closed.incrementAndGet() }
        override fun connect() {}
        override fun usingProxy() = false
    }
    @Test fun cancellationBeforeAttachClosesConnection() {
        val cancellation = ProbeCancellation()
        cancellation.cancel()
        val connection = Connection()
        assertFalse(cancellation.attach(connection))
        assertEquals(1, connection.closed.get())
    }
    @Test fun concurrentCancelAndReleaseCloseExactlyOnce() {
        repeat(100) {
            val cancellation = ProbeCancellation()
            val connection = Connection()
            assertTrue(cancellation.attach(connection))
            val start = CountDownLatch(1)
            val a = Thread { start.await(); cancellation.cancel() }
            val b = Thread { start.await(); cancellation.release(connection) }
            a.start(); b.start(); start.countDown()
            a.join(2000); b.join(2000)
            assertFalse(a.isAlive); assertFalse(b.isAlive)
            assertEquals(1, connection.closed.get())
            assertTrue(cancellation.isCancelled())
        }
    }
    @Test fun activeRequestIsDisconnectedFromAnotherThread() {
        val cancellation = ProbeCancellation()
        val connection = Connection()
        assertTrue(cancellation.attach(connection))
        val done = CountDownLatch(1)
        Thread { cancellation.cancel(); done.countDown() }.start()
        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertEquals(1, connection.closed.get())
    }
}
