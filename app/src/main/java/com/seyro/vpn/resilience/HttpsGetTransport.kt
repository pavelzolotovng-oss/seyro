package com.seyro.vpn.resilience
import java.net.URI
import java.io.IOException
import java.io.InputStream
import java.io.ByteArrayOutputStream
import javax.net.ssl.HttpsURLConnection

class HttpsGetTransport(private val origins: ApiOrigins, private val maxBytes: Int = 1048576,
    private val open: (URI) -> HttpsURLConnection = { it.toURL().openConnection() as HttpsURLConnection }) {
    init { require(maxBytes in 1..1048576) }
    fun get(target: URI): PublicResponse {
        require(target.userInfo == null && target.rawQuery == null && target.rawFragment == null)
        require(origins.candidates.any { it.scheme == target.scheme && it.host == target.host && it.port == target.port })
        val c = open(target)
        try {
            c.instanceFollowRedirects = false
            c.connectTimeout = 5000
            c.readTimeout = 5000
            c.useCaches = false
            c.requestMethod = "GET"
            c.setRequestProperty("Accept", "application/json")
            val status = c.responseCode
            if (status in 300..399) return PublicResponse(status, "")
            if (c.contentLengthLong > maxBytes) throw IOException("Response too large")
            val stream = if (status >= 400) c.errorStream else c.inputStream
            return PublicResponse(status, stream?.use { readBounded(it, maxBytes) } ?: "")
        } finally { c.disconnect() }
    }
    companion object {
        internal fun readBounded(stream: InputStream, limit: Int): String {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val n = stream.read(buffer)
                if (n == -1) break
                if (n > limit - out.size()) throw IOException("Response too large")
                out.write(buffer, 0, n)
            }
            return out.toString("UTF-8")
        }
    }
}
