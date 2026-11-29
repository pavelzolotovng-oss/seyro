package com.seyro.vpn.updates

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateUiTest {
    @Test fun downloadAndOpenInstaller() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val expected = InstrumentationRegistry.getArguments().getString("expectedCode")!!
        val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        fun click(label: String, timeout: Long = 30000) {
            val item = device.wait(Until.findObject(By.text(label).enabled(true)), timeout)
            assertNotNull("Missing button: $label", item)
            item.click()
        }
        click("Настройки")
        fun reveal(label: String) {
            repeat(12) {
                if (device.hasObject(By.text(label))) return
                device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4,
                    device.displayWidth / 2, device.displayHeight / 4, 350)
            }
        }
        reveal("Проверить обновления")
        click("Проверить обновления")
        reveal("Скачать APK")
        click("Скачать APK", 60000)
        assertTrue(device.wait(Until.hasObject(By.text("Обновление готово к установке")), 180000))
        reveal("Установить обновление")
        click("Установить обновление")
        assertTrue("System installer did not appear", device.wait(Until.hasObject(
            By.pkg("com.google.android.packageinstaller")), 30000) ||
            device.wait(Until.hasObject(By.pkg("com.android.packageinstaller")), 10000))
        val file = java.io.File(context.cacheDir, "updates/seyro-$expected.apk")
        assertTrue("Verified APK missing", file.isFile)
    }
}
