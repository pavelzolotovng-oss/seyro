package com.seyro.vpn

import org.json.JSONObject

object TransportSelector {
    data class Candidate(val link: String, val config: String, val transport: String)
    private data class Identity(val host: String, val user: String, val security: String, val serverName: String, val publicKey: String)
    private fun identity(config: String): Identity {
        val outbound = JSONObject(config).getJSONArray("outbounds").getJSONObject(0)
        val target = outbound.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0)
        val stream = outbound.getJSONObject("streamSettings")
        val security = stream.getString("security")
        val settings = stream.optJSONObject(if (security == "reality") "realitySettings" else "tlsSettings")
        return Identity(target.getString("address").lowercase(java.util.Locale.ROOT),
            java.util.UUID.fromString(target.getJSONArray("users").getJSONObject(0).getString("id")).toString(),
            security, settings?.optString("serverName").orEmpty().lowercase(java.util.Locale.ROOT),
            settings?.optString("publicKey").orEmpty())
    }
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
        val selectedIdentity = runCatching { identity(XrayConfig.fromLink(selected, mtu, bypassRu, bypassLan)) }.getOrNull() ?: return null
        return (listOf(selected) + links).distinct().asSequence().mapNotNull { link ->
            runCatching {
                val config = XrayConfig.fromLink(link, mtu, bypassRu, bypassLan)
                val network = JSONObject(config).getJSONArray("outbounds").getJSONObject(0)
                    .getJSONObject("streamSettings").getString("network")
                Candidate(link, config, network).takeIf { identity(config) == selectedIdentity }
            }.getOrNull()
        }.firstOrNull { wanted == null || it.transport == wanted }
    }
}
