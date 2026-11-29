package com.seyro.vpn.updates

import android.content.Context
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object ApkDownloader {
    // Run on a background thread. Only one download at a time.
    @Synchronized
    fun download(context: Context, release: ReleaseInfo, progress: (Long, Long) -> Unit = { _, _ -> }): File {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val temporary = File(directory, "pending.apk")
        val target = File(directory, "seyro-${release.versionCode}.apk")
        if (target.isFile) {
            if (runCatching { ApkVerifier.verify(context, target, release) }.isSuccess) return target
            require(target.delete()) { "Не удалось удалить повреждённый APK" }
        }
        val limit = 200L * 1024 * 1024
        val connection = URL(release.apkUrl).openConnection() as HttpsURLConnection
        connection.useCaches = false
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        try {
            require(connection.responseCode == 200) { "GitHub HTTP ${connection.responseCode}" }
            require(connection.contentLengthLong <= limit) { "APK превышает допустимый размер" }
            val expected = connection.contentLengthLong
            var lastReport = 0L
            progress(0, expected)
            connection.inputStream.use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= limit) { "APK превышает допустимый размер" }
                        output.write(buffer, 0, n)
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastReport >= 250) {
                            progress(total, expected)
                            lastReport = now
                        }
                    }
                    require(total > 0 && (expected < 0 || total == expected)) { "Загрузка APK прервана" }
                    progress(total, expected)
                }
            }
            ApkVerifier.verify(context, temporary, release)
            require(temporary.renameTo(target)) { "Не удалось сохранить APK" }
            return target
        } finally {
            connection.disconnect()
            temporary.delete()
        }
    }
}
