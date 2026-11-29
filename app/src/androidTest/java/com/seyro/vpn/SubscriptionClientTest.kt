package com.seyro.vpn

import android.util.Base64
import org.junit.Assert.*
import org.junit.Test

class SubscriptionClientTest {
    private val tcp = "vless://00000000-0000-4000-8000-000000000001@example.com:443?security=reality&type=tcp#TCP"
    private val xhttp = tcp.replace("type=tcp#TCP", "type=xhttp#XHTTP")
    @Test fun allowedHosts() {
        for (host in listOf("sub.seyro.link", "sub.seyro.ru")) {
            assertTrue(SubscriptionClient.validUrl("https://$host/test"))
        }
    }
    @Test fun unsafeUrls() {
        for (url in listOf("http://sub.seyro.link/test", "https://sub.seyro.link.evil.example/test",
            "https://sub.seyro.link@evil.example/test", "https://sub.seyro.link:444/test",
            "https://sub.seyro.link/test#fragment", "https://sub.seyro.link/")) {
            assertFalse(SubscriptionClient.validUrl(url))
        }
    }
    @Test fun plainAndMixedLines() {
        assertEquals(listOf(tcp, xhttp), SubscriptionClient.parse("\uFEFF#profile\r\n$tcp\r\n$xhttp\n$tcp\n"))
    }
    @Test fun base64Formats() {
        val bytes = "$tcp\n$xhttp".toByteArray(Charsets.UTF_8)
        for (flags in listOf(Base64.DEFAULT, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)) {
            assertEquals(listOf(tcp, xhttp), SubscriptionClient.parse(Base64.encodeToString(bytes, flags)))
        }
    }
    @Test fun invalidPayloads() {
        for (body in listOf("", "<html>login</html>", "not a subscription", "vless://bad")) {
            try {
                SubscriptionClient.parse(body)
                fail("Invalid payload accepted")
            } catch (expected: SubscriptionClient.Failure) { assertTrue(expected.reason.isNotBlank()) }
        }
    }
    @Test fun safeDiagnostics() {
        assertEquals("Сервер подписки: HTTP 403", SubscriptionClient.errorReason(SubscriptionClient.Failure("Сервер подписки: HTTP 403")))
        assertEquals("Ошибка TLS", SubscriptionClient.errorReason(javax.net.ssl.SSLException(tcp)))
        assertEquals("Не удалось разрешить DNS", SubscriptionClient.errorReason(java.net.UnknownHostException(tcp)))
        assertEquals("Истекло время ожидания", SubscriptionClient.errorReason(java.net.SocketTimeoutException(tcp)))
    }
}
