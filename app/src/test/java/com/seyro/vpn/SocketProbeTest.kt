package com.seyro.vpn

import java.net.Socket
import java.net.ServerSocket
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class SocketProbeTest {
    @Test fun cancelledSocketIsClosed() {
        val cancellation = ProbeCancellation()
        cancellation.cancel()
        val socket = Socket()
        assertFalse(cancellation.attach(socket))
        assertTrue(socket.isClosed)
    }

    @Test fun cancellationInterruptsRead() {
        ServerSocket(0).use { server ->
            Socket("127.0.0.1", server.localPort).use { socket ->
                server.accept().use {
                    val cancellation = ProbeCancellation()
                    assertTrue(cancellation.attach(socket))
                    val entered = CountDownLatch(1)
                    val failed = CountDownLatch(1)
                    val reader = Thread {
                        entered.countDown()
                        try { socket.getInputStream().read() }
                        catch (e: IOException) { failed.countDown() }
                    }
                    reader.start()
                    try {
                        assertTrue(entered.await(2, TimeUnit.SECONDS))
                        cancellation.cancel()
                        assertTrue(failed.await(2, TimeUnit.SECONDS))
                        assertTrue(socket.isClosed)
                    } finally {
                        socket.close()
                        reader.join(2000)
                    }
                    assertFalse(reader.isAlive)
                }
            }
        }
    }

    @Test fun statusCodesAreNotConfusedWithSuccess() {
        for (code in listOf(204, 200, 302, 503)) {
            assertEquals(code, TunnelProbe.readStatus("HTTP/1.1 $code Status\r\n".byteInputStream()))
        }
    }

    @Test fun malformedOrOversizedStatusIsRejected() {
        for (line in listOf("HTTP/1.1 204", "HTTP/1.1 204\n", "garbage 204\r\n", "HTTP/1.1 204 " + "x".repeat(1024))) {
            try {
                TunnelProbe.readStatus(line.byteInputStream())
                fail("Invalid status accepted")
            } catch (expected: IOException) {}
        }
    }
}
