package com.seyro.vpn.updates

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

object ApkVerifier {
    @Suppress("DEPRECATION")
    fun verify(context: Context, file: File, release: ReleaseInfo) {
        verifyDigest(file, release.sha256)
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val candidate = requireNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags)) { "Android не распознал APK" }
        require(candidate.packageName == context.packageName) { "Имя пакета APK не совпадает" }
        val oldCode = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
        val newCode = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode else candidate.versionCode.toLong()
        require(newCode == release.versionCode && newCode > oldCode) { "Неверный номер сборки: APK $newCode, ожидается ${release.versionCode}, установлен $oldCode" }
        val oldSigners = if (Build.VERSION.SDK_INT >= 28) installed.signingInfo?.apkContentsSigners else installed.signatures
        val newSigners = if (Build.VERSION.SDK_INT >= 28) candidate.signingInfo?.apkContentsSigners else candidate.signatures
        require(!oldSigners.isNullOrEmpty() && !newSigners.isNullOrEmpty()) { "Не удалось прочитать подпись APK" }
        require(oldSigners.toSet() == newSigners.toSet()) { "Подпись APK отличается от установленной версии. Требуется ручная установка официальной сборки после удаления старой." }
    }
    internal fun verifyDigest(file: File, expected: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        require(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expected.lowercase()) { "SHA-256 APK не совпадает" }
    }
}
