package com.seyro.vpn.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Main-process storage; invoke on a background thread. Never store passwords. */
internal class SecureSessionStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "account-session.v1"))
    private val alias = "seyro.account.session.v1"
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean): SecretKey {
        val existing = keys().getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        check(create) { "Session key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun save(session: ByteArray) = synchronized(lock) {
        require(session.isNotEmpty() && session.size <= 65536)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        val iv = cipher.iv
        check(iv.size == 12)
        val encrypted = cipher.doFinal(session)
        val stream = file.startWrite()
        try {
            stream.write(byteArrayOf(1) + iv + encrypted)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
    fun load(): ByteArray? = synchronized(lock) {
        if (!file.baseFile.exists()) return@synchronized null
        val data = file.openRead().use { input ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                check(buffer.size() + count <= 65565)
                buffer.write(chunk, 0, count)
            }
            val bytes = buffer.toByteArray()
            check(bytes.size <= 65565 && input.read() == -1)
            bytes
        }
        check(data.size >= 30 && data[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, data.copyOfRange(1,13)))
        cipher.doFinal(data,13,data.size-13)
    }
    fun clear() = synchronized(lock) {
        keys().deleteEntry(alias)
        file.delete()
    }
    private companion object { val lock = Any() }
}
