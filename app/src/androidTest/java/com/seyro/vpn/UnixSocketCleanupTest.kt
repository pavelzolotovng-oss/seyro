package com.seyro.vpn

import android.net.LocalServerSocket
import android.net.LocalSocketAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.SocketException

@RunWith(AndroidJUnit4::class)
class UnixSocketCleanupTest {
    @Test fun closedFactoryRejectsNewSockets() {
        val factory = LocalGrpc.UnixFactory("/unused")
        val first = factory.createSocket()
        val second = factory.createSocket()
        factory.close()
        assertTrue(first.isClosed)
        assertTrue(second.isClosed)
        assertTrue(runCatching { factory.createSocket() }.exceptionOrNull() is SocketException)
        factory.close()
    }
    @Test fun closeUnblocksConnectedReader() {
        val name = "seyro-test-" + UUID.randomUUID()
        val executor = Executors.newFixedThreadPool(2)
        val factory = LocalGrpc.UnixFactory(name, LocalSocketAddress.Namespace.ABSTRACT)
        try {
            LocalServerSocket(name).use { server ->
                val client = factory.createSocket()
                client.connect(InetSocketAddress.createUnresolved("localhost", 1))
                server.accept().use { peer ->
                    val entered = CountDownLatch(1)
                    val read = executor.submit<Boolean> {
                        val input = client.getInputStream()
                        entered.countDown()
                        try { input.read() == -1 } catch (e: java.io.IOException) { true }
                    }
                    assertTrue(entered.await(1, TimeUnit.SECONDS))
                    try {
                        read.get(100, TimeUnit.MILLISECONDS)
                        fail("Read was not blocked")
                    } catch (expected: TimeoutException) { }
                    executor.submit { factory.close() }.get(3, TimeUnit.SECONDS)
                    assertTrue("Reader must exit", read.get(1, TimeUnit.SECONDS))
                    assertTrue(client.isClosed)
                }
            }
        } finally {
            executor.shutdownNow()
            factory.close()
        }
    }

    @Test fun concurrentConnectAndClose() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            repeat(50) {
                val name = "seyro-race-" + UUID.randomUUID()
                val factory = LocalGrpc.UnixFactory(name, LocalSocketAddress.Namespace.ABSTRACT)
                LocalServerSocket(name).use {
                    val client = factory.createSocket()
                    val start = CountDownLatch(1)
                    val connect = executor.submit {
                        start.await()
                        try { client.connect(InetSocketAddress.createUnresolved("localhost", 1)) }
                        catch (expected: java.io.IOException) { }
                    }
                    val close = executor.submit { start.await(); factory.close() }
                    start.countDown()
                    connect.get(3, TimeUnit.SECONDS)
                    close.get(3, TimeUnit.SECONDS)
                    assertTrue(client.isClosed)
                    assertTrue(runCatching { factory.createSocket() }.exceptionOrNull() is SocketException)
                }
            }
        } finally { executor.shutdownNow() }
    }
}
