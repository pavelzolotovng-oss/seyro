package com.seyro.vpn

import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import java.io.File

internal object ResourceSnapshots {
 fun sockets(): Map<String,String> = checkNotNull(File("/proc/self/fd").listFiles())
  .mapNotNull { f -> runCatching { android.system.Os.readlink(f.path) }.getOrNull()
   ?.takeIf { it.startsWith("socket:[") }?.let { f.name to it } }.toMap()
 private val inspect by lazy {
  Class.forName("libXray.LibXray").getMethod("inspectSocket", Long::class.javaPrimitiveType)
 }
 fun details(component: String, index: Int, stage: String, sockets: Map<String,String>) {
  sockets.forEach { (fd, inode) ->
   val path = "/proc/self/fd/$fd"
   if (runCatching { android.system.Os.readlink(path) }.getOrNull() == inode) {
    val metadata = inspect.invoke(null, fd.toLong())
    if (runCatching { android.system.Os.readlink(path) }.getOrNull() == inode) {
     val line = "SEYRO_SOCKET,$component,${index+1},$stage,$fd,$inode,$metadata"
     InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply { putString("stream", "\n$line\n") })
    }
   }
  }
 }
 fun report(component: String, index: Int, stage: String, sockets: Map<String,String>) {
  if (component == "VPN" && (index == 0 || index == 49)) details(component,index,stage,sockets)
  val line = "SEYRO_COMPONENT,$component,${index+1},$stage,${sockets.size},$sockets"
  InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply { putString("stream", "\n$line\n") })
 }
 fun finish(component: String, index: Int, before: Map<String,String>, samples: MutableList<Int>) {
  SystemClock.sleep(100)
  val after = sockets()
  report(component,index,"before",before)
  report(component,index,"stop",after)
  samples.add(after.size)
 }
 fun verify(samples: List<Int>) {
  assertTrue("Expected fifty cycles", samples.size == 50)
  assertTrue("Socket growth: $samples", samples.takeLast(5).maxOrNull()!! <= samples.subList(4,10).maxOrNull()!! + 8)
 }
}
