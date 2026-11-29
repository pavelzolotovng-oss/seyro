package com.seyro.vpn.updates

import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class ReleaseInfo(val versionCode: Long, val versionName: String, val apkUrl: String, val sha256: String)

class UpdateChannelUnavailable : IllegalStateException("Канал подписанных обновлений ещё не опубликован")

object ReleaseChecker {
    private const val ENDPOINT = "https://github.com/pavelzolotovng-oss/seyro/releases/download/seyro-alpha/version.json"

    // Call from a background thread.
    fun check(installedVersionCode: Long): ReleaseInfo? {
        val connection = URL(ENDPOINT).openConnection() as HttpsURLConnection
        connection.useCaches = false
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.connectTimeout = 10000
        connection.readTimeout = 15000
        try {
            if (connection.responseCode == 404) throw UpdateChannelUnavailable()
            check(connection.responseCode == 200) { "GitHub HTTP " + connection.responseCode }
            val raw = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(output.size() + n <= 65536)
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
             }
            require(raw.size <= 65536)
            val json = JSONObject(raw.toString(Charsets.UTF_8))
            val code = json.getLong("versionCode")
            if (code <= installedVersionCode) return null
            val url = json.getString("apkUrl")
            require(url.startsWith("https://github.com/pavelzolotovng-oss/seyro/releases/download/"))
            val digest = json.getString("sha256").lowercase()
            require(digest.matches(Regex("[0-9a-f]{64}")))
            return ReleaseInfo(code, json.getString("versionName"), url, digest)
        } finally {
            connection.disconnect()
        }
    }
}
