package com.seyro.vpn.auth

import java.net.URI
import javax.net.ssl.HttpsURLConnection

/** Contract-neutral transport. Call only on a background thread. */
internal class AuthHttpTransport(private val origin: URI) {
    init {
        require(origin.scheme == "https" && origin.host != null &&
            origin.userInfo == null && origin.query == null && origin.fragment == null &&
            (origin.path.isNullOrEmpty() || origin.path == "/"))
    }
    class HttpFailure(val status: Int) : Exception("Authentication HTTP status: $status")
    fun post(path: String, json: ByteArray): ByteArray {
        require(path.startsWith("/") && !path.startsWith("//"))
        require(json.size <= 65536)
        val target = origin.resolve(path)
        require(target.scheme == origin.scheme && target.host == origin.host &&
            target.port == origin.port && target.userInfo == null && target.fragment == null)
        val connection = target.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.requestMethod = "POST"
            connection.useCaches = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            connection.setFixedLengthStreamingMode(json.size)
            connection.outputStream.use { it.write(json) }
            val status = connection.responseCode
            if (status !in 200..299) throw HttpFailure(status)
            return connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    check(out.size() + count <= 65536) { "Authentication response too large" }
                    out.write(chunk, 0, count)
                }
                out.toByteArray()
            }
        } finally { connection.disconnect() }
    }
}
