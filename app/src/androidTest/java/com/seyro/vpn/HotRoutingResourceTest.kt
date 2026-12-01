package com.seyro.vpn

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class HotRoutingResourceTest {
 @Test fun fiftyRoutingCallsReleaseSockets() {
  val context = InstrumentationRegistry.getInstrumentation().targetContext
  val socket = File(context.cacheDir, "grpc-test-" + java.util.UUID.randomUUID().toString().take(8))
  val dir = GeoAssets.prepare(context)
  val root = JSONObject("""{"inbounds":[],"outbounds":[{"tag":"proxy","protocol":"blackhole"},{"tag":"direct","protocol":"freedom"}],"routing":{"domainStrategy":"IPIfNonMatch","rules":[]},"stats":{},"policy":{"system":{"statsOutboundUplink":true,"statsOutboundDownlink":true}}}""")
  root.put("api", JSONObject().put("tag","seyro-stats").put("listen",socket.absolutePath).put("services",JSONArray().put("StatsService").put("RoutingService")))
  root.put("env",JSONObject().put("xray.location.asset",dir.absolutePath))
  try {
   XrayEngine.start(root.toString())
   assertTrue(socket.exists())
   fun countSockets() = checkNotNull(File("/proc/self/fd").listFiles()).count {
    runCatching { android.system.Os.readlink(it.path).startsWith("socket:[") }.getOrDefault(false)
   }
   val samples = mutableListOf<Int>()
   repeat(50) { index ->
    HotRouting.apply(socket.absolutePath, index % 2 == 0, index % 2 == 0)
    android.os.SystemClock.sleep(100)
    samples.add(countSockets())
    android.util.Log.i("SeyroRoutingTest", "SEYRO_ROUTING,${index + 1},${samples.last()}")
   }
   assertTrue("HotRouting socket growth: $samples", samples.takeLast(5).maxOrNull()!! <= samples.subList(4, 10).maxOrNull()!! + 8)
  } finally {
   if (XrayEngine.running()) XrayEngine.stop()
   socket.delete()
  }
  assertFalse(XrayEngine.running())
 }
}
