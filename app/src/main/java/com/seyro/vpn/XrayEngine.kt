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
 fun stop() {
  call("stopXray")
  check(!running()) { "Xray did not stop" }
 }
}
