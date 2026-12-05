package com.seyro.vpn.antidpi

import java.security.KeyPairGenerator
import java.security.Signature
import org.junit.Assert.*
import org.junit.Test

class ProfileSignatureVerifierTest {
    @Test fun verifiesOnlyAuthenticBoundedPayload() {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val payload = "test-profile".toByteArray()
        val signature = Signature.getInstance("Ed25519").run {
            initSign(pair.private)
            update(payload)
            sign()
        }
        val verifier = ProfileSignatureVerifier(pair.public.encoded)
        assertTrue(verifier.verify(payload, signature))
        assertFalse(verifier.verify("changed".toByteArray(), signature))
        assertFalse(verifier.verify(payload, signature.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }))
        assertFalse(verifier.verify(payload, signature.copyOf(63)))
        assertFalse(verifier.verify(byteArrayOf(), signature))
        assertFalse(verifier.verify(ByteArray(65537), signature))
        assertFalse(ProfileSignatureVerifier(ByteArray(44)).verify(payload, signature))
        val other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        assertFalse(ProfileSignatureVerifier(other.public.encoded).verify(payload, signature))
    }
}
