package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
import java.io.IOException
import javax.net.ssl.SSLException
class PublicGetClientTest {
 private val origins = ApiOrigins(listOf("https://a.example","https://b.example"))
 @Test fun transportFallback() {
  val client = PublicGetClient(origins) { if(it.host=="a.example") throw IOException() else PublicResponse(200,"ok") }
  assertEquals("ok",client.get("/fixture").body)
 }
 @Test fun unauthorizedNotRetried() {
  var calls=0
  val client=PublicGetClient(origins){ calls++; PublicResponse(401,"") }
  assertEquals(401,client.get("/fixture").status)
  assertEquals(1,calls)
 }
 @Test(expected=SSLException::class) fun tlsStops() { PublicGetClient(origins){throw SSLException("invalid")}.get("/fixture") }
 @Test(expected=IllegalArgumentException::class) fun rejectQuery() { PublicGetClient(origins){error("unexpected")}.get("/fixture?token=x") }
 @Test fun gatewayFallback() {
  val client=PublicGetClient(origins){PublicResponse(if(it.host=="a.example") 503 else 200,"")}
  assertEquals(200,client.get("/fixture").status)
 }
}
