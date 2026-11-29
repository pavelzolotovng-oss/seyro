package com.seyro.vpn

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class HwidTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun stableIdentity() {
        val first = SubscriptionClient.deviceHeaders(context)["X-HWID"]
        val second = SubscriptionClient.deviceHeaders(context)["X-HWID"]
        val expected = android.provider.Settings.Secure.getString(context.contentResolver,
            android.provider.Settings.Secure.ANDROID_ID)
        assertTrue("HWID missing", !first.isNullOrBlank())
        assertTrue("HWID differs from Android ID", first == expected)
        assertTrue("HWID changed between requests", first == second)
    }
    @Test fun headerContract() {
        val headers = SubscriptionClient.deviceHeaders(context)
        assertEquals(setOf("X-HWID", "X-Device-OS", "X-Ver-OS", "X-Device-Model"), headers.keys)
        assertEquals("Android", headers["X-Device-OS"])
        assertTrue("OS version missing", !headers["X-Ver-OS"].isNullOrBlank())
        assertTrue("Model missing", !headers["X-Device-Model"].isNullOrBlank())
    }
    @Test fun safeHeaderValues() {
        assertTrue("Invalid header value", SubscriptionClient.deviceHeaders(context).values.all {
            it.isNotBlank() && it.length <= 128 && it.all { ch -> ch.code in 32..126 }
        })
    }
}
