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
            return parse(raw.toString(Charsets.UTF_8), installedVersionCode)
        } finally {
            connection.disconnect()
        }
    }
    internal fun parse(raw: String, installedVersionCode: Long): ReleaseInfo? {
        val json = JSONObject(raw)
        val value = json.get("versionCode")
        require(value is Int || value is Long) { "Номер сборки должен быть целым числом" }
        val code = (value as Number).toLong()
        require(code in 1..2100000000L) { "Некорректный номер сборки" }
        if (code <= installedVersionCode) return null
        val url = json.getString("apkUrl")
        require(url.matches(Regex("https://github[.]com/pavelzolotovng-oss/seyro/releases/download/alpha-$code-[0-9]+/seyro[.]apk"))) { "Недопустимый адрес APK" }
        val digest = json.getString("sha256").lowercase()
        require(digest.matches(Regex("[0-9a-f]{64}"))) { "Некорректная SHA-256" }
        val name = json.getString("versionName")
        require(name == "2.0.$code-alpha") { "Некорректная версия" }
        return ReleaseInfo(code, name, url, digest)
    }
}
