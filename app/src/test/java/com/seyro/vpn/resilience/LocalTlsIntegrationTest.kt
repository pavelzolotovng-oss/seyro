package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
import com.sun.net.httpserver.HttpsServer
import com.sun.net.httpserver.HttpsConfigurator
import java.net.*
import java.nio.file.Files
import java.security.KeyStore
import javax.net.ssl.*
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LocalTlsIntegrationTest {
 @Test fun realTlsAndRedirect() {
  val dir=Files.createTempDirectory("seyro-tls").toFile()
  try {
   val file=java.io.File(dir,"test.p12")
   val password="test-only-password".toCharArray()
   val process=ProcessBuilder(java.io.File(System.getProperty("java.home"),"bin/keytool").path,
    "-genkeypair","-alias","local","-keyalg","RSA","-keysize","2048","-validity","2",
    "-dname","CN=localhost","-ext","SAN=dns:localhost","-storetype","PKCS12",
    "-keystore",file.path,"-storepass",String(password),"-keypass",String(password),"-noprompt")
    .redirectErrorStream(true).redirectOutput(java.io.File(dir,"keytool.log")).start()
   if(!process.waitFor(30,TimeUnit.SECONDS)) { process.destroyForcibly(); fail("keytool timeout") }
   assertEquals(0,process.exitValue())
   val keys=KeyStore.getInstance("PKCS12")
   file.inputStream().use { keys.load(it,password) }
   val km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
   km.init(keys,password)
   val trust=KeyStore.getInstance(KeyStore.getDefaultType())
   trust.load(null,null)
   trust.setCertificateEntry("local",keys.getCertificate("local"))
   val tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
   tm.init(trust)
   val serverContext=SSLContext.getInstance("TLS")
   serverContext.init(km.keyManagers,null,null)
   val clientContext=SSLContext.getInstance("TLS")
   clientContext.init(null,tm.trustManagers,null)
   val server=HttpsServer.create(InetSocketAddress("127.0.0.1",0),0)
   server.httpsConfigurator=HttpsConfigurator(serverContext)
   val hits=AtomicInteger()
   server.createContext("/ok") { e ->
    hits.incrementAndGet()
    val body="ok".toByteArray()
    e.sendResponseHeaders(200,body.size.toLong())
    e.responseBody.use { it.write(body) }
    e.close()
   }
   server.createContext("/redirect") { e ->
    e.responseHeaders.add("Location","/ok")
    e.sendResponseHeaders(302,-1)
    e.close()
   }
   server.start()
   try {
    // Map the test-only logical origin to the ephemeral loopback port.
    val origins=ApiOrigins(listOf("https://localhost"))
    val transport=HttpsGetTransport(origins,open={ uri ->
     (URL("https://localhost:${server.address.port}${uri.rawPath}").openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
      sslSocketFactory=clientContext.socketFactory
     }
    })
    val client=PublicGetClient(origins,transport::get)
    assertEquals("ok",client.get("/ok").body)
    assertEquals(302,client.get("/redirect").status)
    assertEquals(1,hits.get())
   } finally { server.stop(0) }
  } finally { dir.deleteRecursively() }
 }
}
