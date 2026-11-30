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
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        context.startActivity(launch)
        assertTrue("SEYRO activity not visible", device.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 60000))
        val settings = device.wait(Until.findObject(By.text("Настройки")), 60000)
        if (settings != null) {
            settings.click()
        } else {
            val description = device.wait(Until.findObject(By.desc("Настройки")), 10000)
            assertNotNull("Missing settings navigation", description)
            description.click()
        }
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
        val ready = By.text("Обновление готово к установке")
        // A published release download can be slow or transiently fail on hosted CI.
        // Retry only when the download button is enabled again; never bypass verification.
        var completed = device.wait(Until.hasObject(ready), 240000)
        if (!completed) {
            val retry = device.findObject(By.text("Скачать APK").enabled(true))
            if (retry != null) retry.click()
            completed = device.wait(Until.hasObject(ready), 240000)
        }
        if (!completed) {
            device.dumpWindowHierarchy(java.io.File(context.cacheDir, "update-ui-failure.xml"))
            val visible = device.findObjects(By.clazz("android.widget.TextView"))
                .mapNotNull { it.text }.filter { it.contains("обновлен", true) || it.contains("APK", true) || it.contains("ошиб", true) }
            fail("Verified update not ready: " + visible.joinToString(" | ").take(500))
        }
        reveal("Установить обновление")
        click("Установить обновление")
        assertTrue("System installer did not appear", device.wait(Until.hasObject(
            By.pkg("com.google.android.packageinstaller")), 30000) ||
            device.wait(Until.hasObject(By.pkg("com.android.packageinstaller")), 10000))
        val file = java.io.File(context.cacheDir, "updates/seyro-$expected.apk")
        assertTrue("Verified APK missing", file.isFile)
        // Host confirms while instrumentation is still alive; package replacement may kill this process.
        println("SEYRO_INSTALLER_READY")
        android.os.SystemClock.sleep(180000)
        fail("Host did not replace the package within the confirmation window")
    }
}
