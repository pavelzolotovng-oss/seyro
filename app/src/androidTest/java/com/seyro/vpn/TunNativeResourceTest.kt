package com.seyro.vpn

import android.os.ParcelFileDescriptor
import org.junit.Test
import org.junit.Assert.*

class TunNativeResourceTest {
 @Test fun fiftyNativeTunCycles() {
  val config = """{"log":{"loglevel":"warning"},"inbounds":[{"tag":"tun","protocol":"tun","settings":{"name":"seyro","MTU":1500}}],"outbounds":[{"tag":"direct","protocol":"freedom"}],"routing":{"rules":[]}}"""
  val samples = mutableListOf<Int>()
  repeat(50) { index ->
   val before = ResourceSnapshots.sockets()
   val pair = ParcelFileDescriptor.createSocketPair()
   try {
    ResourceSnapshots.report("TUN",index,"borrowed",ResourceSnapshots.sockets())
    XrayEngine.startTun(config,pair[0].fd)
    assertTrue(XrayEngine.running())
    ResourceSnapshots.report("TUN",index,"start",ResourceSnapshots.sockets())
   } finally {
    try { if (XrayEngine.running()) XrayEngine.stop() }
    finally { pair[0].close(); pair[1].close() }
   }
   assertFalse(XrayEngine.running())
   ResourceSnapshots.finish("TUN",index,before,samples)
  }
  ResourceSnapshots.verify(samples)
 }
}
