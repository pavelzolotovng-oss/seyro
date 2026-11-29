package com.seyro.vpn

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class GeoRoutingTest {
 private val link = "vless://00000000-0000-4000-8000-000000000001@example.com:443?security=reality&sni=example.com&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&type=tcp"
 @Test fun routingSwitches() {
  for (ru in listOf(false,true)) for (lan in listOf(false,true)) {
   val root = JSONObject(XrayConfig.fromLink(link, 1400, ru, lan))
   val routing = root.getJSONObject("routing")
   assertEquals("IPIfNonMatch", routing.getString("domainStrategy"))
   val rules = routing.getJSONArray("rules")
   val values = mutableSetOf<String>()
   for (i in 0 until rules.length()) {
    val rule = rules.getJSONObject(i)
    assertEquals("direct", rule.getString("outboundTag"))
    for (key in listOf("ip","domain")) {
     val a = rule.optJSONArray(key) ?: continue
     for (j in 0 until a.length()) values.add(a.getString(j))
    }
   }
   assertEquals(ru, values.contains("geoip:ru"))
   assertEquals(ru, values.contains("geosite:category-ru"))
   assertEquals(ru, values.contains("domain:ru"))
   assertEquals(ru, values.contains("domain:xn--p1ai"))
   assertEquals(lan, values.contains("geoip:private"))
   assertEquals((if (ru) 2 else 0) + (if (lan) 1 else 0), rules.length())
   assertEquals("proxy", root.getJSONArray("outbounds").getJSONObject(0).getString("tag"))
   assertEquals("freedom", root.getJSONArray("outbounds").getJSONObject(1).getString("protocol"))
  }
 }
 @Test fun nativeGeoLoad() {
  val context = InstrumentationRegistry.getInstrumentation().targetContext
  val dir = GeoAssets.prepare(context)
  XrayEngine.verifyGeo(dir)
  val root = JSONObject(XrayConfig.fromLink(link, 1500, true, true))
  // No TUN descriptor or external VPN credentials are needed to test the router.
  root.put("inbounds", JSONArray())
  root.put("outbounds", JSONArray().put(JSONObject().put("tag","proxy").put("protocol","blackhole"))
   .put(JSONObject().put("tag","direct").put("protocol","freedom")))
  root.put("env", JSONObject().put("xray.location.asset",dir.absolutePath))
  XrayEngine.validate(root.toString())
 }
}
