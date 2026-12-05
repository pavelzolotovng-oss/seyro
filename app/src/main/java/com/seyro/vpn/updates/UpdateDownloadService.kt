package com.seyro.vpn.updates

import android.app.*
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.IOException
import javax.net.ssl.SSLException

class UpdateDownloadService : Service() {
    internal data class State(val release: ReleaseInfo, val running: Boolean, val bytes: Long = 0,
        val total: Long = -1, val file: File? = null, val error: String? = null)
    companion object {
        internal val state = MutableStateFlow<State?>(null)
        private const val CHANNEL = "seyro_download"
        private const val ID = 46701
    }
    override fun onBind(intent: Intent?): IBinder? = null
    private fun notification(message: String, bytes: Long = 0, total: Long = -1): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, com.seyro.vpn.MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("SEYRO — обновление").setContentText(message).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100, if (total > 0) (bytes * 100 / total).toInt().coerceIn(0,100) else 0, total <= 0)
            .build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (state.value?.running == true) return START_NOT_STICKY
        val release = try {
            ReleaseChecker.parse(requireNotNull(intent?.getStringExtra("metadata")), 0)
        } catch (_: Exception) { null }
        if (release == null) { stopSelf(); return START_NOT_STICKY }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Загрузка обновлений", NotificationManager.IMPORTANCE_LOW))
        manager.cancel(ID + 1)
        startForeground(ID, notification("Загрузка APK"))
        state.value = State(release, true)
        Thread {
            try {
                var file: File? = null
                for (attempt in 1..3) {
                    try {
                        file = ApkDownloader.download(applicationContext, release) { bytes, total ->
                            state.value = State(release, true, bytes, total)
                            manager.notify(ID, notification("Загрузка APK", bytes, total))
                        }
                        break
                    } catch (e: IOException) {
                        if (e is SSLException || attempt == 3) throw e
                        Thread.sleep(attempt * 2000L)
                    }
                }
                state.value = State(release, false, file = checkNotNull(file))
            } catch (e: Exception) {
                state.value = State(release, false, error = e.message ?: e.javaClass.simpleName)
            } finally {
                android.os.Handler(mainLooper).post {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    if (state.value?.file != null) {
                        val open = PendingIntent.getActivity(this, 1, Intent(this, com.seyro.vpn.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                        manager.notify(ID + 1, Notification.Builder(this, CHANNEL)
                            .setSmallIcon(android.R.drawable.stat_sys_download_done)
                            .setContentTitle("SEYRO — обновление готово")
                            .setContentText("Откройте приложение для установки")
                            .setContentIntent(open).setAutoCancel(true).build())
                    }
                    stopSelf()
                }
            }
        }.start()
        return START_NOT_STICKY
    }
}
