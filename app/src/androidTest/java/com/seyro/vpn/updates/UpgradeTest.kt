package com.seyro.vpn.updates

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("vpn_settings", 0)
    private val subscription = context.getSharedPreferences("subscription", 0)
    private fun hwid(): String = requireNotNull(android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ANDROID_ID)).also { check(it.isNotBlank()) }
    @Test fun seed() {
        assertTrue(prefs.edit().putString("test_hwid_before_upgrade", hwid()).commit())
        assertTrue(prefs.edit().putString("theme", "Тёмная").putBoolean("bypass_ru", false).putStringSet("excluded_apps", setOf("com.example.test")).commit())
        assertTrue(subscription.edit().putString("url", "https://sub.seyro.link/test-fixture").commit())
    }
    @Test fun verifyUpgrade() {
        assertTrue("Android ID changed after upgrade", prefs.getString("test_hwid_before_upgrade", null) == hwid())
        assertEquals("Тёмная", prefs.getString("theme", null))
        assertFalse(prefs.getBoolean("bypass_ru", true))
        assertEquals(setOf("com.example.test"), prefs.getStringSet("excluded_apps", emptySet()))
        val requireEncrypted = InstrumentationRegistry.getArguments().getString("requireEncrypted") == "true"
        if (requireEncrypted || subscription.getInt("encrypted_schema", 0) == 1) {
            val rawBefore = subscription.getString("url", null)
            // UI baseline can contain newer storage code than the published target.
            // Verify the persisted ciphertext independently of the installed app API.
            if (requireEncrypted) {
                val store = com.seyro.vpn.ServerStore(context)
                assertEquals("https://sub.seyro.link/test-fixture", store.subscriptionUrl())
            } else {
                val bytes = android.util.Base64.decode(requireNotNull(rawBefore).removePrefix("gcm1:"), android.util.Base64.NO_WRAP)
                val keys = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(javax.crypto.Cipher.DECRYPT_MODE, keys.getKey("seyro.subscription.aes.v1", null), javax.crypto.spec.GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                cipher.updateAAD("url".toByteArray(Charsets.UTF_8))
                assertEquals("https://sub.seyro.link/test-fixture", String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
            }
            assertTrue(subscription.getString("url", null)!!.startsWith("gcm1:"))
            assertEquals(1, subscription.getInt("encrypted_schema", 0))
        } else {
            assertEquals("https://sub.seyro.link/test-fixture", subscription.getString("url", null))
        }
        val expected = InstrumentationRegistry.getArguments().getString("expectedCode")!!.toLong()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val actual = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        assertEquals(expected, actual)
    }
}
