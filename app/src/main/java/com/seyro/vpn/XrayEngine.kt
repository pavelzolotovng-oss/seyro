package com.seyro.vpn

import org.json.JSONObject

/** Native core lifecycle only. Does not establish an Android VPN tunnel. */
object XrayEngine {
 private val invokeMethod by lazy {
  Class.forName("libXray.LibXray").getMethod("invoke", String::class.java)
 }

 @Synchronized
 private fun call(method: String, payload: JSONObject = JSONObject()): JSONObject {
  val request = JSONObject().put("apiVersion", 3).put("method", method).put("payload", payload)
  val response = JSONObject(invokeMethod.invoke(null, request.toString()) as String)
  check(response.optBoolean("success")) { "Xray operation failed: $method" }
  return response.optJSONObject("data") ?: JSONObject()
 }

 @Synchronized
 fun verifyGeo(dir: java.io.File) {
  for ((name, type, required) in listOf(
   Triple("geoip", "ip", setOf("RU", "PRIVATE")),
   Triple("geosite", "domain", setOf("CATEGORY-RU"))
  )) {
   val report = java.io.File(dir, "$name.json")
   check(!report.exists() || report.delete())
   call("countGeoData", JSONObject().put("datDir", dir.absolutePath).put("name", name).put("geoType", type))
   val codes = JSONObject(report.readText()).getJSONArray("codes")
   val present = (0 until codes.length()).map { codes.getJSONObject(it) }
    .filter { it.optInt("ruleCount") > 0 }
    .map { it.getString("code").uppercase(java.util.Locale.ROOT) }.toSet()
   check(present.containsAll(required)) { "$name missing geo categories: " + (required - present) }
  }
 }

 fun version(): String = call("xrayVersion").getString("version")
 fun running(): Boolean = call("getXrayState").getBoolean("running")
 fun validate(config: String) {
  call("testXray", JSONObject().put("xrayJson", config))
 }
 @Synchronized
 fun start(config: String) {
  check(!running()) { "Xray already running" }
  validate(config)
  call("runXray", JSONObject().put("xrayJson", config))
  check(running()) { "Xray did not start" }
 }
 @Synchronized
 fun startTun(config: String, fd: Int) {
  require(fd >= 0)
  val root = JSONObject(config)
  val env = root.optJSONObject("env") ?: JSONObject()
  env.put("xray.tun.fd", fd.toString())
  root.put("env", env)
  val inbounds = root.getJSONArray("inbounds")
  check((0 until inbounds.length()).count { inbounds.getJSONObject(it).optString("protocol") == "tun" } == 1)
  // Validate the configuration without constructing a second native TUN.
  val validation = JSONObject(root.toString())
  val validationInbounds = org.json.JSONArray()
  for (i in 0 until inbounds.length()) {
   val inbound = inbounds.getJSONObject(i)
   if (inbound.optString("protocol") != "tun") validationInbounds.put(inbound)
  }
  validation.put("inbounds", validationInbounds)
  validation.getJSONObject("env").remove("xray.tun.fd")
  check(!running()) { "Xray already running" }
  validate(validation.toString())
  try {
   call("runXray", JSONObject().put("xrayJson", root.toString()))
   check(running()) { "Xray did not start" }
  } catch (failure: Throwable) {
   // The pinned Android native TUN constructor may close its input on
   // failure. Do not retry or close a potentially recycled descriptor.
   // Process termination releases all remaining kernel-owned resources.
   android.os.Process.killProcess(android.os.Process.myPid())
   throw failure
  }
 }
 @Synchronized
 fun stop() {
  call("stopXray")
  check(!running()) { "Xray did not stop" }
 }
}
