package com.seyro.vpn

import android.net.LocalServerSocket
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
}
