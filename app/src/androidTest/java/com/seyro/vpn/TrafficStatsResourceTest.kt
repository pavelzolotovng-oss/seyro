package com.seyro.vpn

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TrafficStatsResourceTest {
 @Test fun fiftySamplerCycles() {
  val context = InstrumentationRegistry.getInstrumentation().targetContext
  val socket = File(context.cacheDir, "grpc-test-" + java.util.UUID.randomUUID().toString().take(8))
  val dir = GeoAssets.prepare(context)
  val root = JSONObject("""{"inbounds":[],"outbounds":[{"tag":"proxy","protocol":"blackhole"},{"tag":"direct","protocol":"freedom"}],"routing":{"domainStrategy":"IPIfNonMatch","rules":[]},"stats":{},"policy":{"system":{"statsOutboundUplink":true,"statsOutboundDownlink":true}}}""")
  root.put("api", JSONObject().put("tag","seyro-stats").put("listen",socket.absolutePath).put("services",JSONArray().put("StatsService").put("RoutingService")))
  root.put("env",JSONObject().put("xray.location.asset",dir.absolutePath))
  try {
   XrayEngine.start(root.toString())
   assertTrue(socket.exists())
   val samples = mutableListOf<Int>()
   repeat(50) { index ->
    val before = ResourceSnapshots.sockets()
    TrafficStats.Sampler(socket.absolutePath).use { sampler ->
     assertNull(sampler.sample())
     ResourceSnapshots.report("STATS", index, "sample", ResourceSnapshots.sockets())
     Thread.sleep(50)
     assertNotNull(sampler.sample())
    }
    ResourceSnapshots.finish("STATS", index, before, samples)
   }
   ResourceSnapshots.verify(samples)
  } finally {
   if (XrayEngine.running()) XrayEngine.stop()
   socket.delete()
  }
  assertFalse(XrayEngine.running())
 }
}
