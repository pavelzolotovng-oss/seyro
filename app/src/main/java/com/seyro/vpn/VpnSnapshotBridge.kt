package com.seyro.vpn

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException

/** Read-only IPC boundary; keep in the VPN owner's process when isolation is enabled. */
class VpnSnapshotBridge : Service() {
    private var revision = 0L
    private val processStartedAt = android.os.Process.getStartElapsedRealtime()
    private val endpoint = Messenger(Handler(Looper.getMainLooper()) { request ->
        if (request.what != READ || request.sendingUid != applicationInfo.uid) {
            return@Handler true
        }
        val reply = request.replyTo ?: return@Handler true
        if (request.arg1 == RESOURCE_REPORT) {
            val memory = android.os.Debug.MemoryInfo()
            android.os.Debug.getMemoryInfo(memory)
            val runtime = Runtime.getRuntime()
            val report = Message.obtain(null, RESOURCES).apply {
                data = Bundle().apply {
                    putInt("pid", android.os.Process.myPid())
                    putLong("processStartedAt", processStartedAt)
                    val descriptors = checkNotNull(java.io.File("/proc/self/fd").listFiles())
                    putInt("fd", descriptors.size)
                    putInt("tun", descriptors.count {
                        runCatching { android.system.Os.readlink(it.path).substringAfterLast('/') == "tun" }.getOrDefault(false)
                    })
                    putInt("nativePssKiB", memory.nativePss)
                    putBoolean("running", XrayEngine.running())
                    putBoolean("statsReady", TrafficStats.speed.value != null)
                    putBundle("sockets", Bundle().apply {
                        descriptors.forEach { fd ->
                            val target = runCatching { android.system.Os.readlink(fd.path) }.getOrNull()
                            if (target != null && target.startsWith("socket:[")) putString(fd.name, target)
                        }
                    })
                    putInt("threads", java.io.File("/proc/self/task").list()?.size ?: -1)
                    putLong("javaKiB", (runtime.totalMemory() - runtime.freeMemory()) / 1024)
                    putLong("nativeKiB", android.os.Debug.getNativeHeapAllocatedSize() / 1024)
                    putInt("pssKiB", memory.totalPss)
                    putString("phase", SeyroVpnService.state.value)
                }
            }
            try { reply.send(report) } catch (_: RemoteException) {}
            return@Handler true
        }
        val snapshot = Message.obtain(null, SNAPSHOT).apply {
            data = Bundle().apply {
                putLong("revision", ++revision)
                putInt("pid", android.os.Process.myPid())
                putLong("processStartedAt", processStartedAt)
                putString("phase", SeyroVpnService.state.value)
                putLong("connectedSince", SeyroVpnService.connectedSince.value)
                putString("routingStatus", SeyroVpnService.routingStatus.value)
                TrafficStats.speed.value?.let {
                    putDouble("downMbps", it.down)
                    putDouble("upMbps", it.up)
                }
                TunnelProbe.latencyMs.value?.let { putLong("latencyMs", it) }
            }
        }
        try {
            reply.send(snapshot)
        } catch (_: RemoteException) {
            // Client disappeared; no subscription or resource is retained.
        }
        true
    })

    override fun onBind(intent: Intent?): IBinder = endpoint.binder

    companion object {
        const val READ = 1
        const val SNAPSHOT = 2
        const val RESOURCE_REPORT = 3
        const val RESOURCES = 4
    }
}
