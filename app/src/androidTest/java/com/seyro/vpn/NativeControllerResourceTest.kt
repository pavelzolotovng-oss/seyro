package com.seyro.vpn

import org.junit.Test
import org.junit.Assert.*
import java.lang.reflect.Proxy

class NativeControllerResourceTest {
 private val lib = Class.forName("libXray.LibXray")
 private val type = Class.forName("libXray.DialerController")
 private val callback = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
  when(method.name) {
   "protectFd" -> true
   "hashCode" -> 1
   "toString" -> "test controller"
   "equals" -> false
   else -> error(method.name)
  }
 }
 @Test fun fiftyDnsCycles() {
  val samples = mutableListOf<Int>()
  repeat(50) { index ->
   val before = ResourceSnapshots.sockets()
   try {
    lib.getMethod("setDNS",type,String::class.java).invoke(null,callback,"127.0.0.1:53")
    ResourceSnapshots.report("DNS",index,"set",ResourceSnapshots.sockets())
   } finally { lib.getMethod("resetDNS").invoke(null) }
   ResourceSnapshots.finish("DNS",index,before,samples)
  }
  ResourceSnapshots.verify(samples)
 }
 @Test fun fiftyDialerOwnerCycles() {
  val owner = NativeOwner<Any>()
  val samples = mutableListOf<Int>()
  var registrations = 0
  repeat(50) { index ->
   val before = ResourceSnapshots.sockets()
   val token = Any()
   owner.acquire(token) {
    lib.getMethod("registerDialerController",type).invoke(null,callback)
    registrations++
   }
   try {
    assertTrue(owner.withOwner(false) { it === token })
    ResourceSnapshots.report("DIALER",index,"acquire",ResourceSnapshots.sockets())
   } finally { owner.release(token) {} }
   assertFalse(owner.withOwner(false) { true })
   ResourceSnapshots.finish("DIALER",index,before,samples)
  }
  assertEquals(1,registrations)
  ResourceSnapshots.verify(samples)
 }
}
