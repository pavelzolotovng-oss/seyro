package com.seyro.vpn

import org.json.JSONObject

object TransportSelector {
    data class Candidate(val link: String, val config: String, val transport: String)
    fun fallback(primary: Candidate, links: List<String>, preference: String, mtu: Int,
                 bypassRu: Boolean, bypassLan: Boolean): Candidate? {
        if (preference != "Авто") return null
        val alternate = when (primary.transport) {
            "tcp" -> "Reality XHTTP"
            "xhttp" -> "Reality TCP"
            else -> return null
        }
        return choose(primary.link, links, alternate, mtu, bypassRu, bypassLan)
    }
    fun choose(selected: String, links: List<String>, preference: String, mtu: Int,
               bypassRu: Boolean, bypassLan: Boolean): Candidate? {
        val wanted = when (preference) {
            "Reality TCP" -> "tcp"
            "Reality XHTTP" -> "xhttp"
            else -> null
        }
        return (listOf(selected) + links).distinct().asSequence().mapNotNull { link ->
            runCatching {
                val config = XrayConfig.fromLink(link, mtu, bypassRu, bypassLan)
                val network = JSONObject(config).getJSONArray("outbounds").getJSONObject(0)
                    .getJSONObject("streamSettings").getString("network")
                Candidate(link, config, network)
            }.getOrNull()
        }.firstOrNull { wanted == null || it.transport == wanted }
    }
}
