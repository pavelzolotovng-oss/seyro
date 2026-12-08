package com.seyro.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class VpnSnapshotBridgeTest {
    @Test fun snapshotsAreReadOnlyAndRevisionIncreases() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val endpoints = LinkedBlockingQueue<IBinder>()
        val replies = LinkedBlockingQueue<android.os.Bundle>()
        val receiver = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what == VpnSnapshotBridge.SNAPSHOT || message.what == VpnSnapshotBridge.RESOURCES) replies.offer(message.data)
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                endpoints.offer(binder)
            }
            override fun onServiceDisconnected(name: ComponentName) {}
        }
        assertTrue(context.bindService(Intent(context, VpnSnapshotBridge::class.java), connection, Context.BIND_AUTO_CREATE))
        try {
            val remote = Messenger(requireNotNull(endpoints.poll(10, TimeUnit.SECONDS)))
            fun request(): android.os.Bundle {
                remote.send(Message.obtain(null, VpnSnapshotBridge.READ).apply { replyTo = receiver })
                return requireNotNull(replies.poll(10, TimeUnit.SECONDS))
            }
            val first = request()
            val second = request()
            assertTrue(first.getLong("revision") > 0)
            assertTrue(second.getLong("revision") > first.getLong("revision"))
            assertNotNull(second.getString("phase"))
            val expectedKeys = setOf("revision", "phase", "connectedSince", "routingStatus", "pid", "processStartedAt")
            assertEquals(expectedKeys, first.keySet())
            assertEquals(expectedKeys, second.keySet())
            assertTrue(first.getInt("pid") > 0)
            assertNotEquals("VPN must be isolated from instrumentation/UI", android.os.Process.myPid(), first.getInt("pid"))
            remote.send(Message.obtain(null, VpnSnapshotBridge.READ).apply {
                arg1 = VpnSnapshotBridge.RESOURCE_REPORT
                replyTo = receiver
            })
            val resources = requireNotNull(replies.poll(10, TimeUnit.SECONDS))
            assertEquals(first.getInt("pid"), resources.getInt("pid"))
            assertEquals(first.getLong("processStartedAt"), resources.getLong("processStartedAt"))
            assertTrue(resources.getInt("fd", -1) > 0)
            assertTrue(resources.getInt("threads", -1) > 0)
            assertTrue(resources.getLong("javaKiB", -1) >= 0)
            assertTrue(resources.getLong("nativeKiB", -1) >= 0)
            assertTrue(resources.getInt("pssKiB", -1) > 0)
            assertEquals(first.getInt("pid"), second.getInt("pid"))
            assertTrue(first.getLong("processStartedAt", -1) >= 0)
            assertEquals(first.getLong("processStartedAt"), second.getLong("processStartedAt"))
            val info = context.packageManager.getServiceInfo(ComponentName(context, VpnSnapshotBridge::class.java), 0)
            assertFalse(info.exported)
        } finally {
            context.unbindService(connection)
        }
    }
}
