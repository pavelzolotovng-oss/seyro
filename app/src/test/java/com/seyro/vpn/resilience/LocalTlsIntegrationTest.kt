package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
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
   val server=serverContext.serverSocketFactory.createServerSocket(0, 8, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
   val hits=AtomicInteger()
   val executor=java.util.concurrent.Executors.newSingleThreadExecutor()
   val task=executor.submit {
    repeat(2) {
     server.accept().use { socket ->
      socket.soTimeout=5000
      val reader=socket.getInputStream().bufferedReader(Charsets.US_ASCII)
      val request=reader.readLine()
      while (!reader.readLine().isNullOrEmpty()) {}
      val response=if(request.startsWith("GET /redirect ")) {
       "HTTP/1.1 302 Found\r\nLocation: /ok\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
      } else {
       check(request.startsWith("GET /ok "))
       hits.incrementAndGet()
       "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
      }
      socket.getOutputStream().apply { write(response.toByteArray(Charsets.US_ASCII)); flush() }
     }
    }
   }
   try {
    // Map the test-only logical origin to the ephemeral loopback port.
    val origins=ApiOrigins(listOf("https://localhost"))
    val transport=HttpsGetTransport(origins,open={ uri ->
     (URL("https://localhost:${server.localPort}${uri.rawPath}").openConnection(Proxy.NO_PROXY) as HttpsURLConnection).apply {
      sslSocketFactory=clientContext.socketFactory
     }
    })
    val client=PublicGetClient(origins,transport::get)
    assertEquals("ok",client.get("/ok").body)
    assertEquals(302,client.get("/redirect").status)
    assertEquals(1,hits.get())
    task.get(10,TimeUnit.SECONDS)
   } finally { server.close(); executor.shutdownNow(); assertTrue(executor.awaitTermination(10,TimeUnit.SECONDS)) }
  } finally { dir.deleteRecursively() }
 }
}
