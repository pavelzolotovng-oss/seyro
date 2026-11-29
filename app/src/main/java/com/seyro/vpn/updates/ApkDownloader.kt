package com.seyro.vpn.updates

import android.content.Context
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object ApkDownloader {
    private fun openAsset(raw: String): HttpsURLConnection {
        var url = URL(raw)
        repeat(6) {
            require(url.protocol == "https" && url.userInfo == null &&
                (url.port == -1 || url.port == 443) &&
                url.host.lowercase() in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")) { "Недопустимый адрес загрузки APK" }
            val conn = url.openConnection() as HttpsURLConnection
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Accept-Encoding", "identity")
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            try {
                if (conn.responseCode !in listOf(301, 302, 303, 307, 308)) return conn
                val location = requireNotNull(conn.getHeaderField("Location")) { "GitHub не вернул адрес APK" }
                url = URL(url, location)
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            conn.disconnect()
        }
        error("Слишком много перенаправлений GitHub")
    }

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
        val connection = openAsset(release.apkUrl)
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
