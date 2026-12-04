package com.seyro.vpn.resilience

import java.net.URI

/** Explicit trusted origins only; no automatic credential forwarding. */
class ApiOrigins(origins: List<String>) {
    val candidates: List<URI> = origins.map { raw ->
        val uri = URI(raw)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
            uri.query == null && uri.fragment == null && (uri.path.isNullOrEmpty() || uri.path == "/") &&
            (uri.port == -1 || uri.port == 443)) { "Invalid HTTPS origin" }
        URI("https", null, uri.host.lowercase(java.util.Locale.ROOT), -1, "/", null, null)
    }.distinct().also { require(it.isNotEmpty()) }
}
