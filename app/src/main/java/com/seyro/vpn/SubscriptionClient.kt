package com.seyro.vpn

import java.net.URI
import javax.net.ssl.HttpsURLConnection
import android.util.Base64

object SubscriptionClient {
    private const val LIMIT = 1024 * 1024

    fun validUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && uri.host.equals("sub.seyro.link", true) &&
            uri.userInfo == null && uri.fragment == null &&
            (uri.port == -1 || uri.port == 443) &&
            !uri.rawPath.isNullOrBlank() && uri.rawPath != "/"
    }.getOrDefault(false)

    /** Blocking network operation; call only from a worker thread. */
    fun fetch(url: String): List<String> {
        require(validUrl(url))
        val connection = URI(url).toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "text/plain, application/octet-stream")
            connection.setRequestProperty("User-Agent", "SEYRO-Android/2.0")
            check(connection.responseCode == 200) { "Subscription HTTP error" }
            check(connection.contentLengthLong <= LIMIT)
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(output.size() + n <= LIMIT)
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            }
            val raw = bytes.toString(Charsets.UTF_8).trim()
            val decoded = if (raw.startsWith("vless://")) raw else {
                val data = runCatching { Base64.decode(raw, Base64.DEFAULT) }
                    .getOrElse { Base64.decode(raw, Base64.URL_SAFE) }
                data.toString(Charsets.UTF_8)
            }
            return decoded.lineSequence().map { it.trim() }.filter { line ->
                runCatching {
                    val uri = URI(line)
                    uri.scheme == "vless" && !uri.host.isNullOrBlank() &&
                        uri.port in 1..65535 && !uri.userInfo.isNullOrBlank()
                }.getOrDefault(false)
            }.distinct().take(1000).toList().also { check(it.isNotEmpty()) { "No VLESS servers" } }
        } finally {
            connection.disconnect()
        }
    }
}
