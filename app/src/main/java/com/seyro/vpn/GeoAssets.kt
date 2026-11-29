package com.seyro.vpn

import android.content.Context
import java.io.File
import java.security.MessageDigest

object GeoAssets {
 private val hashes = mapOf(
  "geoip.dat" to "eedb24b3b9fcba27e06b92c0428dab90d9496083091ae4cf39e11387fd99d0e2",
  "geosite.dat" to "b48730b86bba8e04b62a89f9a91cc31f58224d6e9f54c0f957fb726b6c0d9a43"
 )
 private fun digest(file: File): String {
  val md = MessageDigest.getInstance("SHA-256")
  file.inputStream().use { input ->
   val buffer = ByteArray(65536)
   while (true) { val n = input.read(buffer); if (n < 0) break; md.update(buffer,0,n) }
  }
  return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
 }
 @Synchronized fun prepare(context: Context): File {
  val dir = File(context.filesDir, "geo").apply { mkdirs() }
  for ((name, hash) in hashes) {
   val file = File(dir,name)
   if (file.isFile && digest(file) == hash) continue
   val tmp = File(dir,"$name.tmp")
   try {
    context.assets.open("geo/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } }
    check(digest(tmp) == hash) { "Invalid geo database" }
    check(tmp.renameTo(file)) { "Cannot install geo database" }
   } finally { tmp.delete() }
  }
  return dir
 }
}
