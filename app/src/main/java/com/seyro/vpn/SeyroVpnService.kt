package com.seyro.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.util.Log

class SeyroVpnService : VpnService() {
    private val tun by lazy { TunController(this) }
    private var protector: SocketProtector? = null
    private var ownsCore = false

    companion object {
        const val START = "com.seyro.vpn.START"
        const val STOP = "com.seyro.vpn.STOP"
        const val CONFIG = "xray_config"
        const val MTU = "mtu"
        private const val CHANNEL = "seyro_vpn"
        private const val ID = 42
    }

    private fun notification(status: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "SEYRO VPN", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, SeyroVpnService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("SEYRO VPN")
            .setContentText(status)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Отключить", stop).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != START) {
            shutdown()
            stopSelf()
            return START_NOT_STICKY
        }
        if (ownsCore) return START_NOT_STICKY
        try {
            startForeground(ID, notification("Подключение…"))
            check(prepare(this) == null) { "VPN permission required" }
            val config = requireNotNull(intent.getStringExtra(CONFIG))
            val mtu = intent.getIntExtra(MTU, 1500)
            check(!XrayEngine.running())
            protector = SocketProtector(this).also { it.register() }
            tun.establish(mtu, {
                addAddress("10.77.0.2", 30)
                addRoute("0.0.0.0", 0)
                addDnsServer("1.1.1.1")
                addAddress("fd77::2", 64)
                addRoute("::", 0)
            }) { fd ->
                ownsCore = true
                XrayEngine.startTun(config, fd)
            }
            getSystemService(NotificationManager::class.java)
                .notify(ID, notification("Ядро запущено"))
        } catch (failure: Exception) {
            Log.e("SeyroVpnService", "VPN startup failed: " + failure.javaClass.simpleName)
            shutdown()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun shutdown() {
        if (ownsCore) {
            runCatching { if (XrayEngine.running()) XrayEngine.stop() }
                .onFailure { Log.e("SeyroVpnService", "Core stop failed") }
            ownsCore = false
        }
        runCatching { tun.close() }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onRevoke() {
        try { shutdown() } finally { stopSelf() }
    }

    override fun onDestroy() {
        try { shutdown() } finally { super.onDestroy() }
    }
}
