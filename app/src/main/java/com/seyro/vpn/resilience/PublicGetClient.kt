package com.seyro.vpn.resilience
import java.net.URI
import java.io.IOException
import javax.net.ssl.SSLException

data class PublicResponse(val status: Int, val body: String)
class PublicGetClient(private val origins: ApiOrigins, private val transport: (URI) -> PublicResponse) {
    constructor(origins: ApiOrigins) : this(origins, HttpsGetTransport(origins)::get)
    fun get(path: String): PublicResponse {
        val relative = URI(path)
        require(path.startsWith("/") && !path.startsWith("//") && !path.contains('\\') && relative.rawAuthority == null && relative.rawQuery == null && relative.rawFragment == null)
        var last: IOException? = null
        for (origin in origins.candidates) {
            val target = origin.resolve(relative)
            require(target.host == origin.host && target.scheme == origin.scheme && target.port == origin.port)
            try {
                val result = transport(target)
                if (result.status !in listOf(502, 503, 504)) return result
                last = IOException("Service unavailable")
            } catch (e: SSLException) { throw e }
            catch (e: IOException) { last = e }
        }
        throw last ?: IOException("No available origin")
    }
}
