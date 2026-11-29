package com.seyro.vpn
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class CoreSubscriptionTest {
    private fun profile(network: String): JSONObject = JSONObject("""{"remarks":"Москва","inbounds":[{"protocol":"socks"}],"outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"example.com","port":443,"users":[{"id":"11111111-1111-4111-8111-111111111111","encryption":"none"}]}]},"streamSettings":{"network":"$network","security":"reality","realitySettings":{"serverName":"example.com"},"xhttpSettings":{"path":"/test","mode":"auto"}}},{"tag":"direct","protocol":"freedom"}],"dns":{"servers":["1.1.1.1"]}}""")
    @Test fun parseAndLabel() {
        val links = SubscriptionClient.parse(JSONArray().put(profile("tcp")).put(profile("xhttp")).toString())
        assertEquals(2, links.size)
        assertEquals("Москва", ServerStore.label(links.first()))
    }
    @Test fun adaptToTun() {
        val source = profile("xhttp")
        val result = JSONObject(XrayConfig.fromProfile(source.toString(), 1400, true, true))
        assertEquals("tun", result.getJSONArray("inbounds").getJSONObject(0).getString("protocol"))
        assertEquals("/test", result.getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings").getJSONObject("xhttpSettings").getString("path"))
        assertEquals("1.1.1.1", result.getJSONObject("dns").getJSONArray("servers").getString(0))
        assertEquals(3, result.getJSONObject("routing").getJSONArray("rules").length())
    }
    @Test fun selectTransport() {
        val tcp = profile("raw").toString()
        val xhttp = profile("xhttp").toString()
        assertEquals("xhttp", TransportSelector.choose(tcp, listOf(tcp,xhttp), "Reality XHTTP",1500,true,true)?.transport)
        assertEquals("tcp", TransportSelector.choose(tcp, listOf(tcp,xhttp), "Reality TCP",1500,true,true)?.transport)
    }
}
