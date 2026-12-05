package com.seyro.vpn.antidpi

import java.security.KeyFactory
import java.security.Signature
import java.security.GeneralSecurityException
import java.security.spec.X509EncodedKeySpec

/** Verification only; callers must separately validate schema, expiry and version. */
internal class ProfileSignatureVerifier(trustedKey: ByteArray) {
    private val key = trustedKey.copyOf()
    fun verify(payload: ByteArray, signature: ByteArray): Boolean {
        if (payload.isEmpty() || payload.size > MAX_PAYLOAD_BYTES ||
            signature.size != 64 || key.size != 44) return false
        return try {
            val publicKey = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(key))
            Signature.getInstance("Ed25519").run {
                initVerify(publicKey)
                update(payload)
                verify(signature)
            }
        } catch (_: GeneralSecurityException) {
            false
        } catch (_: java.security.ProviderException) {
            false
        }
    }
    companion object {
        const val MAX_PAYLOAD_BYTES = 65536
    }
}
