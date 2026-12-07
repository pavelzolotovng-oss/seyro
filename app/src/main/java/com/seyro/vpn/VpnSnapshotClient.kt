package com.seyro.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal data class VpnSnapshot(val phase: String, val connectedSince: Long, val routingStatus: String, val speed: TrafficStats.Speed? = null, val latencyMs: Long? = null, val pid: Int = 0, val processStartedAt: Long = 0)

/** Main-thread-owned, read-only client. No VPN commands cross this bridge. */
internal class VpnSnapshotClient(context: Context) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val epochs = VpnProcessEpoch()
    private val current = MutableStateFlow<VpnSnapshot?>(null)
    val snapshots: StateFlow<VpnSnapshot?> = current
    private var connection: Connection? = null
    private var requested = false
    private var allowProcessCreation = true
    private val retry = Runnable { if (requested) connect() }

    private fun requireMain() = check(Looper.myLooper() == Looper.getMainLooper())

    fun start(allowProcessCreation: Boolean = true) {
        requireMain()
        if (requested && this.allowProcessCreation != allowProcessCreation) disconnect()
        this.allowProcessCreation = allowProcessCreation
        requested = true
        handler.removeCallbacks(retry)
        connect()
    }

    private fun connect() {
        if (!requested || connection != null) return
        val c = Connection(epochs.attach())
        connection = c
        try {
            c.bound = app.bindService(Intent(app, VpnSnapshotBridge::class.java), c, if (allowProcessCreation) Context.BIND_AUTO_CREATE else 0)
            if (!c.bound) {
                // A failed passive bind must also release its registered connection.
                runCatching { app.unbindService(c) }
                reconnect()
            }
            else handler.postDelayed(c.timeout, 5000)
        } catch (_: SecurityException) {
            reconnect()
        }
    }

    fun stop() {
        requireMain()
        requested = false
        handler.removeCallbacks(retry)
        disconnect()
    }

    private fun reconnect() {
        disconnect()
        if (requested) {
            handler.removeCallbacks(retry)
            handler.postDelayed(retry, 2000)
        }
    }

    private fun disconnect() {
        val c = connection ?: return
        connection = null
        epochs.detach(c.epoch)
        current.value = null
        handler.removeCallbacks(c.poll)
        handler.removeCallbacks(c.timeout)
        c.binder?.let { runCatching { it.unlinkToDeath(c.death, 0) } }
        c.binder = null
        if (c.bound) {
            c.bound = false
            runCatching { app.unbindService(c) }
        }
    }

    private inner class Connection(val epoch: Long) : ServiceConnection {
        var bound = false
        var binder: IBinder? = null
        val death = IBinder.DeathRecipient { handler.post { lost() } }
        private fun lost() { if (connection === this) reconnect() }
        val timeout = Runnable { lost() }
        private var awaitingReply = false
        private val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (connection === this && awaitingReply && message.what == VpnSnapshotBridge.SNAPSHOT &&
                message.sendingUid == app.applicationInfo.uid) {
                val data = message.data
                val phase = data.getString("phase")
                val routing = data.getString("routingStatus")
                val revision = data.getLong("revision", -1)
                val pid = data.getInt("pid", 0)
                val started = data.getLong("processStartedAt", -1)
                if (phase != null && routing != null && data.containsKey("connectedSince") &&
                    pid > 0 && started >= 0 && revision > 0 && epochs.accept(epoch, revision)) {
                    awaitingReply = false
                    handler.removeCallbacks(timeout)
                    val speed = if (data.containsKey("downMbps") && data.containsKey("upMbps")) {
                        val down = data.getDouble("downMbps")
                        val up = data.getDouble("upMbps")
                        if (down.isFinite() && up.isFinite() && down >= 0 && up >= 0) TrafficStats.Speed(down, up) else null
                    } else null
                    val latency = if (data.containsKey("latencyMs")) data.getLong("latencyMs").takeIf { it >= 0 } else null
                    current.value = VpnSnapshot(phase, data.getLong("connectedSince"), routing, speed, latency, pid, started)
                    handler.postDelayed(poll, 1000)
                }
            }
            true
        })
        val poll: Runnable = object : Runnable {
            override fun run() {
                if (connection !== this@Connection) return
                if (awaitingReply) return
                val target = binder ?: return
                try {
                    awaitingReply = true
                    Messenger(target).send(Message.obtain(null, VpnSnapshotBridge.READ).apply { replyTo = reply })
                    handler.postDelayed(timeout, 5000)
                } catch (_: RemoteException) { lost() }
            }
        }
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (connection !== this) return
            awaitingReply = false
            binder = service
            try {
                service.linkToDeath(death, 0)
                handler.removeCallbacks(poll)
                handler.removeCallbacks(timeout)
                handler.post(poll)
            } catch (_: RemoteException) { lost() }
        }
        override fun onServiceDisconnected(name: ComponentName) = lost()
        override fun onBindingDied(name: ComponentName) = lost()
        override fun onNullBinding(name: ComponentName) = lost()
    }
}
