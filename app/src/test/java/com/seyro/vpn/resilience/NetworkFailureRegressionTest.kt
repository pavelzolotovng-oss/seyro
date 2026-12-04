package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
import java.net.SocketTimeoutException
class NetworkFailureRegressionTest {
 private val origins=ApiOrigins(listOf("https://a.example","https://b.example"))
 @Test fun timeoutFallsBack() {
  val visited=mutableListOf<String>()
  val client=PublicGetClient(origins) { uri ->
   visited.add(uri.host)
   if(uri.host=="a.example") throw SocketTimeoutException("read timeout")
   PublicResponse(200,"ok")
  }
  assertEquals("ok",client.get("/public").body)
  assertEquals(listOf("a.example","b.example"),visited)
 }
 @Test fun redirectIsNotRetried() {
  var calls=0
  val client=PublicGetClient(origins) { calls++; PublicResponse(302,"") }
  assertEquals(302,client.get("/public").status)
  assertEquals(1,calls)
 }
}
