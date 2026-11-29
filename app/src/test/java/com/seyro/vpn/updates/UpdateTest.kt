package com.seyro.vpn.updates

import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import java.io.File

class UpdateTest {
    private val hash = "a".repeat(64)
    private val url = "https://github.com/pavelzolotovng-oss/seyro/releases/download/alpha-21-1/seyro.apk"
    private fun metadata(code: Long = 21, address: String = url, digest: String = hash, name: String = "2.0.$code-alpha") =
        JSONObject().put("versionCode", code).put("versionName", name).put("apkUrl", address).put("sha256", digest).toString()

    @Test fun newerVersion() { assertEquals(21L, ReleaseChecker.parse(metadata(), 20)?.versionCode) }
    @Test fun sameVersion() { assertNull(ReleaseChecker.parse(metadata(), 21)) }
    @Test fun olderVersion() { assertNull(ReleaseChecker.parse(metadata(), 22)) }
    @Test(expected = IllegalArgumentException::class) fun invalidVersion() { ReleaseChecker.parse(metadata(0), 0) }
    @Test(expected = IllegalArgumentException::class) fun foreignHost() { ReleaseChecker.parse(metadata(address = "https://evil.example/seyro.apk"), 20) }
    @Test(expected = IllegalArgumentException::class) fun insecureUrl() { ReleaseChecker.parse(metadata(address = url.replace("https:", "http:")), 20) }
    @Test(expected = IllegalArgumentException::class) fun pathTraversal() { ReleaseChecker.parse(metadata(address = url.replace("seyro.apk", "../seyro.apk")), 20) }
    @Test(expected = IllegalArgumentException::class) fun invalidDigest() { ReleaseChecker.parse(metadata(digest = "bad"), 20) }
    @Test(expected = IllegalArgumentException::class) fun wrongVersionName() { ReleaseChecker.parse(metadata(name = "2.0.22-alpha"), 20) }
    @Test(expected = IllegalArgumentException::class) fun fractionalVersion() { ReleaseChecker.parse(JSONObject(metadata()).put("versionCode", 21.5).toString(), 20) }
    @Test(expected = IllegalArgumentException::class) fun stringVersion() { ReleaseChecker.parse(JSONObject(metadata()).put("versionCode", "21").toString(), 20) }
    @Test(expected = IllegalArgumentException::class) fun wrongReleaseTag() { ReleaseChecker.parse(metadata(address = url.replace("alpha-21-", "alpha-22-")), 20) }
    @Test fun validDigest() {
        val file = File.createTempFile("seyro-test", ".apk")
        try {
            file.writeText("abc")
            ApkVerifier.verifyDigest(file, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        } finally { file.delete() }
    }
    @Test(expected = IllegalArgumentException::class) fun corruptDigest() {
        val file = File.createTempFile("seyro-test", ".apk")
        try {
            file.writeText("corrupt")
            ApkVerifier.verifyDigest(file, hash)
        } finally { file.delete() }
    }
}
