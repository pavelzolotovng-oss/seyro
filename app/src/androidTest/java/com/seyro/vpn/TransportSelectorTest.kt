package com.seyro.vpn

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransportSelectorTest {
    private val id = "11111111-1111-4111-8111-111111111111"
    private fun link(type: String, port: Int, user: String = id, host: String = "example.com", sni: String = "example.org", key: String = "A".repeat(43)): String {
        val options = if (type == "xhttp") "&path=%2Fseyro-xhttp%2F&mode=auto" else "&flow=xtls-rprx-vision"
        return "vless://$user@$host:$port?security=reality&type=$type&sni=$sni&pbk=$key&sid=abcd$options"
    }
    private val tcp = link("tcp", 22230)
    private val http = link("xhttp", 443)
    private fun choose(links: List<String>, preference: String = "Reality XHTTP") =
        TransportSelector.choose(tcp, links, preference, 1400, true, true)

    @Test fun compatiblePortsAndReverseFallback() {
        val primary = requireNotNull(choose(listOf(http), "Авто"))
        val alternate = requireNotNull(TransportSelector.fallback(primary, listOf(http), "Авто", 1400, true, true))
        assertEquals(http, alternate.link)
        assertEquals(tcp, TransportSelector.fallback(alternate, listOf(tcp), "Авто", 1400, true, true)?.link)
    }
    @Test fun rejectsDifferentIdentity() {
        for (candidate in listOf(link("xhttp",443,user="22222222-2222-4222-8222-222222222222"),
            link("xhttp",443,host="other.example.com"), link("xhttp",443,sni="other.example.org"),
            link("xhttp",443,key="B".repeat(43)))) {
            assertNull(choose(listOf(candidate)))
        }
    }
    @Test fun manualPreferenceDoesNotFallback() {
        val primary = requireNotNull(choose(listOf(http), "Reality TCP"))
        assertNull(TransportSelector.fallback(primary, listOf(http), "Reality TCP", 1400, true, true))
    }
    @Test fun preservesTransportAndRouting() {
        val root = JSONObject(requireNotNull(choose(listOf("invalid",http))).config)
        val stream = root.getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings")
        assertEquals("reality", stream.getString("security"))
        assertEquals("/seyro-xhttp/", stream.getJSONObject("xhttpSettings").getString("path"))
        assertEquals("auto", stream.getJSONObject("xhttpSettings").getString("mode"))
        assertEquals("example.org", stream.getJSONObject("realitySettings").getString("serverName"))
        assertEquals(3, root.getJSONObject("routing").getJSONArray("rules").length())
        val raw = JSONObject(requireNotNull(choose(listOf(http), "Reality TCP")).config)
        assertEquals("xtls-rprx-vision", raw.getJSONArray("outbounds").getJSONObject(0).getJSONObject("settings").getJSONArray("vnext").getJSONObject(0).getJSONArray("users").getJSONObject(0).getString("flow"))
    }
}
