package com.seyro.vpn.updates

import android.content.Context
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

object ApkDownloader {
    // Run on a background thread. Only one download at a time.
    @Synchronized
    fun download(context: Context, release: ReleaseInfo): File {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val temporary = File(directory, "pending.tmp")
        val target = File(directory, "seyro-${release.versionCode}.apk")
        val limit = 200L * 1024 * 1024
        val connection = URL(release.apkUrl).openConnection() as HttpsURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        try {
            require(connection.responseCode == 200)
            require(connection.contentLengthLong <= limit)
            connection.inputStream.use { input ->
                temporary.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= limit)
                        output.write(buffer, 0, n)
                    }
                }
            }
            ApkVerifier.verify(context, temporary, release)
            require(temporary.renameTo(target))
            return target
        } finally {
            connection.disconnect()
            temporary.delete()
        }
    }
}
