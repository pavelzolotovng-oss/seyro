package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
import java.io.IOException
import java.net.URI
class HttpsGetTransportTest {
 @Test fun exactLimitAccepted() { assertEquals("abcd", HttpsGetTransport.readBounded("abcd".byteInputStream(),4)) }
 @Test(expected=IOException::class) fun oversizedRejected() { HttpsGetTransport.readBounded("abcde".byteInputStream(),4) }
 @Test(expected=IllegalArgumentException::class) fun untrustedOriginRejected() {
  HttpsGetTransport(ApiOrigins(listOf("https://a.example")),open={error("must not connect")}).get(URI("https://b.example/"))
 }
 @Test(expected=IllegalArgumentException::class) fun queryRejected() {
  HttpsGetTransport(ApiOrigins(listOf("https://a.example")),open={error("must not connect")}).get(URI("https://a.example/?secret=x"))
 }
}
