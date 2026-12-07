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
        fun click(label: String, timeout: Long = 30000) {
            val item = device.wait(Until.findObject(By.text(label).enabled(true)), timeout)
            assertNotNull("Missing button: $label", item)
            item.click()
        }
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        // The emulator launcher can show an ANR dialog over an otherwise resumed app.
        // Recover only the confirmed launcher dialog, never a SEYRO or installer ANR.
        val visible = By.pkg(context.packageName).depth(0)
        val deadlineLaunch = android.os.SystemClock.elapsedRealtime() + 60000
        context.startActivity(launch)
        while (!device.hasObject(visible) && android.os.SystemClock.elapsedRealtime() < deadlineLaunch) {
            val launcherAnr = device.findObject(By.pkg("android").textContains("Pixel Launcher isn't responding"))
            if (launcherAnr != null) {
                val close = device.findObject(By.pkg("android").text("Close app"))
                assertNotNull("Launcher ANR cannot be dismissed", close)
                close.click()
                device.executeShellCommand("am start -W -n " + requireNotNull(launch.component).flattenToString())
            }
            android.os.SystemClock.sleep(250)
        }
        assertTrue("SEYRO activity not visible", device.hasObject(visible))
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
        val check = By.text("Проверить обновления")
        val download = By.text("Скачать APK")
        val actionDeadline = android.os.SystemClock.elapsedRealtime() + 90000
        var checks = 0
        while (!device.hasObject(By.text("Скачать APK").enabled(true)) &&
            android.os.SystemClock.elapsedRealtime() < actionDeadline) {
            val checkButton = device.findObject(By.text("Проверить обновления").enabled(true))
            if (checkButton != null && checks < 2) {
                assertFalse("Two update actions visible", device.hasObject(download))
                checkButton.click()
                checks++
                android.os.SystemClock.sleep(1000)
            } else if (!device.hasObject(check) && !device.hasObject(download)) {
                device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4,
                    device.displayWidth / 2, device.displayHeight / 4, 350)
            }
            android.os.SystemClock.sleep(500)
        }
        if (!device.hasObject(By.text("Скачать APK").enabled(true))) {
            device.dumpWindowHierarchy(java.io.File(context.cacheDir, "update-action-failure.xml"))
            fail("Download action missing: " + device.findObjects(By.clazz("android.widget.TextView"))
                .mapNotNull { it.text }.joinToString(" | ").take(1000))
        }
        assertFalse("Check action still visible", device.hasObject(By.text("Проверить обновления")))
        assertFalse("Install action visible before verification", device.hasObject(By.text("Установить обновление")))
        click("Скачать APK", 60000)
        val permission = device.wait(Until.findObject(By.pkg("com.google.android.permissioncontroller").res("com.google.android.permissioncontroller:id/permission_allow_button")), 3000)
        permission?.click()
        val fileInBackground = java.io.File(context.cacheDir, "updates/seyro-$expected.apk")
        assertTrue("Cannot background SEYRO", device.pressHome())
        try {
            device.sleep()
            assertFalse("Screen remains on", device.isScreenOn)
            val deadline = android.os.SystemClock.elapsedRealtime() + 240000
            while (!fileInBackground.isFile && android.os.SystemClock.elapsedRealtime() < deadline) {
                android.os.SystemClock.sleep(500)
            }
            assertTrue("Verified APK not completed in background", fileInBackground.isFile)
            assertFalse("Screen unexpectedly woke during download", device.isScreenOn)
        } finally {
            device.wakeUp()
            device.executeShellCommand("wm dismiss-keyguard")
            device.executeShellCommand("am start -W -n " + requireNotNull(launch.component).flattenToString())
        }
        assertTrue("SEYRO did not return", device.wait(Until.hasObject(visible), 30000))
        if (!device.hasObject(By.text("Установить обновление")) && !device.hasObject(By.text("Обновление готово к установке"))) {
            device.findObject(By.text("Настройки"))?.click()
            reveal("Обновление готово к установке")
        }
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
        assertFalse("Download action visible after verification", device.hasObject(By.text("Скачать APK")))
        assertFalse("Check action visible after verification", device.hasObject(By.text("Проверить обновления")))
        click("Установить обновление")
        assertTrue("System installer did not appear", device.wait(Until.hasObject(
            By.pkg("com.google.android.packageinstaller")), 30000) ||
            device.wait(Until.hasObject(By.pkg("com.android.packageinstaller")), 10000))
        val file = java.io.File(context.cacheDir, "updates/seyro-$expected.apk")
        assertTrue("Verified APK missing", file.isFile)
        // Use the existing UiAutomation connection; a second shell uiautomator
        // session can terminate while instrumentation owns accessibility.
        val packages = listOf("com.google.android.packageinstaller", "com.android.packageinstaller")
        val labels = listOf("Update", "Install", "Обновить", "Установить")
        val deadline = android.os.SystemClock.elapsedRealtime() + 30000
        var confirmation: UiObject2? = null
        while (confirmation == null && android.os.SystemClock.elapsedRealtime() < deadline) {
            for (pkg in packages) {
                for (label in labels) {
                    confirmation = device.findObject(By.pkg(pkg).text(label).enabled(true))
                    if (confirmation != null) break
                }
                if (confirmation != null) break
            }
            if (confirmation == null) android.os.SystemClock.sleep(500)
        }
        assertNotNull("System installer confirmation not found", confirmation)
        val button = requireNotNull(confirmation)
        val center = button.visibleCenter
        assertTrue("Invalid confirmation coordinates", center.x > 0 && center.y > 0)
        // Host taps only coordinates verified by this test, avoiding a second UIAutomation session.
        println("SEYRO_INSTALLER_READY ${center.x} ${center.y}")
        android.os.SystemClock.sleep(180000)
        fail("Host did not replace the package within the confirmation window")
    }
}
