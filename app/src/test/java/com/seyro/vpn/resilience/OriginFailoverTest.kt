package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
import java.io.IOException
import javax.net.ssl.SSLException
class OriginFailoverTest {
 @Test fun fallback() {
  val selector = OriginFailover(ApiOrigins(listOf("https://a.example","https://b.example")))
  assertEquals("b.example", selector.select { if(it.host=="a.example") throw IOException() else true }?.host)
 }
 @Test(expected=SSLException::class) fun tlsFailureStops() {
  OriginFailover(ApiOrigins(listOf("https://a.example","https://b.example"))).select { throw SSLException("invalid") }
 }
 @Test(expected=IllegalArgumentException::class) fun rejectHttp() { ApiOrigins(listOf("http://a.example")) }
 @Test fun unavailable() { assertNull(OriginFailover(ApiOrigins(listOf("https://a.example"))).select { false }) }
}
