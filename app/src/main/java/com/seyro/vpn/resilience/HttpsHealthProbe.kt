package com.seyro.vpn.resilience

import java.net.URI
import javax.net.ssl.HttpsURLConnection

class HttpsHealthProbe(private val origins: ApiOrigins, private val healthPath: String) {
    init { require(healthPath.startsWith("/") && !healthPath.startsWith("//") && !healthPath.contains('\\') && URI(healthPath).rawQuery == null && URI(healthPath).rawFragment == null) }
    fun check(origin: URI): Boolean {
        require(origin in origins.candidates)
        val target = origin.resolve(healthPath)
        require(target.scheme == origin.scheme && target.host == origin.host && target.port == origin.port)
        val connection = target.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.requestMethod = "HEAD"
            connection.useCaches = false
            return connection.responseCode in 200..299
        } finally {
            connection.disconnect()
        }
    }
}
