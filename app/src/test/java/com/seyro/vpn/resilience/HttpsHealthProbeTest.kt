package com.seyro.vpn.resilience
import org.junit.Test
import org.junit.Assert.*
import java.net.URI
class HttpsHealthProbeTest {
 private val origins = ApiOrigins(listOf("https://a.example"))
 @Test(expected=IllegalArgumentException::class) fun rejectCrossOriginPath() { HttpsHealthProbe(origins, "//b.example/health") }
 @Test(expected=IllegalArgumentException::class) fun rejectQuery() { HttpsHealthProbe(origins, "/health?token=x") }
 @Test(expected=IllegalArgumentException::class) fun rejectFragment() { HttpsHealthProbe(origins, "/health#x") }
 @Test(expected=IllegalArgumentException::class) fun rejectUntrustedOrigin() { HttpsHealthProbe(origins, "/health").check(URI("https://b.example/")) }
 @Test fun acceptsRelativeHealthPath() { assertNotNull(ApiAvailability(origins, "/health")) }
}
