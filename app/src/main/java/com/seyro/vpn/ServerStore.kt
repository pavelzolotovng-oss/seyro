package com.seyro.vpn

import android.content.Context
import org.json.JSONArray
import java.net.URI

class ServerStore(context: Context) {
    private val prefs = SubscriptionStorage(context)
    fun servers(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("servers", "[]"))
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())
    fun selected(): String? = prefs.getString("selected", null)?.takeIf { it in servers() }
    fun select(link: String) {
        require(link in servers())
        prefs.write(mapOf("selected" to link))
    }
    fun replace(url: String, links: List<String>, details: SubscriptionClient.Result? = null) {
        require(SubscriptionClient.validUrl(url) && links.isNotEmpty())
        val previous = selected().takeIf { prefs.getString("url", null) == url }
        prefs.write(mapOf(
            "url" to url,
            "servers" to JSONArray(links).toString(),
            "selected" to (previous?.takeIf { it in links } ?: links.first()),
            "subscription_info" to details?.info,
            "profile_title" to details?.title,
            "metadata" to details?.let { org.json.JSONObject(it.metadata).toString() }
        ), System.currentTimeMillis())
    }
    fun subscriptionUrl(): String? = prefs.getString("url", null)
    fun clear() { prefs.clear() }
    companion object {
        fun label(link: String): String = runCatching {
            if (link.trimStart().startsWith("{")) {
                val profile = org.json.JSONObject(link)
                return@runCatching profile.optString("remarks").takeIf { it.isNotBlank() }?.take(100) ?: "SEYRO"
            }
            val uri = URI(link)
            uri.fragment?.takeIf { it.isNotBlank() }?.take(100) ?: "${uri.host}:${uri.port}"
        }.getOrDefault("IN")
    }
}
