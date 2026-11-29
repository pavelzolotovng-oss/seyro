package com.seyro.vpn

import java.net.URI
import java.net.URLDecoder
import java.util.UUID
import org.json.JSONObject
import org.json.JSONArray

object XrayConfig {
    private fun obj(vararg pairs: Pair<String, Any>): JSONObject =
        JSONObject().apply { pairs.forEach { (key, value) -> put(key, value) } }

    fun fromLink(link: String, mtu: Int = 1500): String {
        require(mtu in listOf(1280, 1400, 1500))
        val uri = URI(link)
        require(uri.scheme == "vless" && !uri.host.isNullOrBlank() && uri.port in 1..65535)
        val id = UUID.fromString(uri.userInfo).toString()
        val query = mutableMapOf<String, String>()
        fun decode(s: String) = URLDecoder.decode(s, "UTF-8")
        uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.forEach {
            val parts = it.split('=', limit = 2)
            require(parts.size == 2)
            require(query.put(decode(parts[0]), decode(parts[1])) == null)
        }
        require(query["security"] == "reality")
        require(query["encryption"].orEmpty() in listOf("", "none"))
        val network = query["type"] ?: "tcp"
        require(network in listOf("tcp", "raw", "xhttp"))
        val flow = query["flow"].orEmpty()
        require(flow.isEmpty() || (network != "xhttp" && flow == "xtls-rprx-vision"))
        val reality = obj("serverName" to requireNotNull(query["sni"]).also { require(it.isNotBlank()) },
            "publicKey" to requireNotNull(query["pbk"]).also { require(it.matches(Regex("[A-Za-z0-9_-]{43}"))) },
            "shortId" to query["sid"].orEmpty().also { require(it.length <= 16 && it.length % 2 == 0 && it.matches(Regex("[0-9a-fA-F]*"))) },
            "fingerprint" to (query["fp"] ?: "chrome"), "spiderX" to (query["spx"] ?: "/"))
        val stream = obj("network" to (if (network == "raw") "tcp" else network), "security" to "reality", "realitySettings" to reality)
        if (network == "xhttp") {
            val mode = query["mode"] ?: "auto"
            require(mode in listOf("auto", "packet-up", "stream-up", "stream-one"))
            stream.put("xhttpSettings", obj("path" to (query["path"] ?: "/"), "host" to query["host"].orEmpty(), "mode" to mode))
        }
        val user = obj("id" to id, "encryption" to "none", "flow" to flow)
        val outbound = obj("tag" to "proxy", "protocol" to "vless",
            "settings" to obj("vnext" to JSONArray().put(obj("address" to uri.host, "port" to uri.port, "users" to JSONArray().put(user)))),
            "streamSettings" to stream)
        return obj("log" to obj("loglevel" to "warning"),
            "inbounds" to JSONArray().put(obj("tag" to "tun", "protocol" to "tun", "settings" to obj("name" to "seyro", "MTU" to mtu))),
            "outbounds" to JSONArray().put(outbound)).toString()
    }
}
