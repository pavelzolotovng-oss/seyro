package com.seyro.vpn.updates

import android.content.Context
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object ApkDownloader {
    private fun openAsset(raw: String, offset: Long): HttpsURLConnection {
        var url = URL(raw)
        repeat(6) {
            require(url.protocol == "https" && url.userInfo == null &&
                (url.port == -1 || url.port == 443) &&
                url.host.lowercase() in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")) { "Недопустимый адрес загрузки APK" }
            val conn = url.openConnection() as HttpsURLConnection
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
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
        require(release.sha256.matches(Regex("[0-9a-f]{64}")))
        val temporary = File(directory, "pending-${release.versionCode}-${release.sha256}.apk")
        val target = File(directory, "seyro-${release.versionCode}.apk")
        if (target.isFile) {
            if (runCatching { ApkVerifier.verify(context, target, release) }.isSuccess) return target
            require(target.delete()) { "Не удалось удалить повреждённый APK" }
        }
        val limit = 200L * 1024 * 1024
        if (temporary.length() > limit) require(temporary.delete())
        var offset = temporary.length()
        val connection = openAsset(release.apkUrl, offset)
        var preserve = false
        try {
            val response = connection.responseCode
            if (response == 416 && offset > 0) {
                require(temporary.delete())
                throw java.io.IOException("Сервер отклонил докачку; повторная загрузка")
            }
            val expected: Long
            if (response == 206 && offset > 0) {
                val range = requireNotNull(connection.getHeaderField("Content-Range"))
                val match = requireNotNull(Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(range))
                val (start, end, size) = match.destructured
                expected = size.toLong()
                require(start.toLong() == offset && expected in 1..limit && end.toLong() == expected - 1 && offset < expected)
                require(connection.contentLengthLong == -1L || connection.contentLengthLong == expected - offset)
            } else {
                require(response == 200) { "GitHub HTTP $response" }
                offset = 0
                expected = connection.contentLengthLong
                require(expected <= limit)
            }
            var lastReport = 0L
            progress(offset, expected)
            java.io.FileOutputStream(temporary, offset > 0).use { output ->
                preserve = true
                connection.inputStream.use { input ->
                    val buffer = ByteArray(65536)
                    var total = offset
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= limit && (expected < 0 || total <= expected))
                        output.write(buffer, 0, n)
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastReport >= 250) {
                            progress(total, expected)
                            lastReport = now
                        }
                    }
                    if (total <= 0 || (expected >= 0 && total != expected)) throw java.io.IOException("Загрузка APK прервана")
                    progress(total, expected)
                }
            }
            preserve = false
            ApkVerifier.verify(context, temporary, release)
            require(temporary.renameTo(target)) { "Не удалось сохранить APK" }
            return target
        } catch (e: Exception) {
            if (e !is java.io.IOException || e is javax.net.ssl.SSLException) preserve = false
            throw e
        } finally {
            connection.disconnect()
            if (!preserve) temporary.delete()
        }
    }
}
