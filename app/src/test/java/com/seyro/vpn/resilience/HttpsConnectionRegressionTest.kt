package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
import java.net.URI
import java.net.SocketTimeoutException
import java.io.InputStream
import javax.net.ssl.HttpsURLConnection
import java.security.cert.Certificate
class HttpsConnectionRegressionTest {
 private val origin=URI("https://a.example/")
 private val origins=ApiOrigins(listOf(origin.toString()))
 private class Connection(uri: URI, val status: Int): HttpsURLConnection(uri.toURL()) {
  var closed=false
  var read=false
  override fun connect() {}
  override fun disconnect() { closed=true }
  override fun usingProxy()=false
  override fun getCipherSuite()="test"
  override fun getLocalCertificates(): Array<Certificate>?=null
  override fun getServerCertificates(): Array<Certificate>?=null
  override fun getResponseCode(): Int {
   assertFalse(instanceFollowRedirects)
   assertEquals(5000,readTimeout)
   assertEquals(5000,connectTimeout)
   return status
  }
  override fun getInputStream(): InputStream {
   read=true
   return object: InputStream() {
    override fun read(): Int { throw SocketTimeoutException("test timeout") }
   }
  }
 }
 @Test fun redirectDoesNotReadBody() {
  val c=Connection(origin,302)
  assertEquals(302,HttpsGetTransport(origins,open={c}).get(origin).status)
  assertFalse(c.read)
  assertTrue(c.closed)
 }
 @Test fun readTimeoutDisconnects() {
  val c=Connection(origin,200)
  try {
   HttpsGetTransport(origins,open={c}).get(origin)
   fail("Expected timeout")
  } catch(e: SocketTimeoutException) {
   assertTrue(c.read)
   assertTrue(c.closed)
  }
 }
}
