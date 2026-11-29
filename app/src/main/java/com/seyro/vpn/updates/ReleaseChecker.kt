package com.seyro.vpn.updates

import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class ReleaseInfo(val versionCode: Long, val versionName: String, val apkUrl: String, val sha256: String)

object ReleaseChecker {
    private const val ENDPOINT = "https://github.com/pavelzolotovng-oss/seyro/releases/latest/download/version.json"

    // Call from a background thread.
    fun check(installedVersionCode: Long): ReleaseInfo? {
        val connection = URL(ENDPOINT).openConnection() as HttpsURLConnection
        connection.connectTimeout = 10000
        connection.readTimeout = 15000
        try {
            check(connection.responseCode == 200) { "Release metadata unavailable" }
            val raw = connection.inputStream.use { it.readNBytes(65537) }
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
