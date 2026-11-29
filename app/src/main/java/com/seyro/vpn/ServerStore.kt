package com.seyro.vpn

import android.content.Context
import org.json.JSONArray
import java.net.URI

class ServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("subscription", Context.MODE_PRIVATE)
    fun servers(): List<String> = runCatching {
        val array = JSONArray(prefs.getString("servers", "[]"))
        (0 until array.length()).map { array.getString(it) }
    }.getOrDefault(emptyList())
    fun selected(): String? = prefs.getString("selected", null)?.takeIf { it in servers() }
    fun select(link: String) {
        require(link in servers())
        prefs.edit().putString("selected", link).apply()
    }
    fun replace(url: String, links: List<String>, details: SubscriptionClient.Result? = null) {
        require(SubscriptionClient.validUrl(url) && links.isNotEmpty())
        val previous = selected().takeIf { prefs.getString("url", null) == url }
        prefs.edit().putString("url", url)
            .putString("servers", JSONArray(links).toString())
            .putString("selected", previous?.takeIf { it in links } ?: links.first())
            .putLong("updated_at", System.currentTimeMillis())
            .putString("subscription_info", details?.info)
            .putString("profile_title", details?.title)
            .putString("metadata", details?.let { org.json.JSONObject(it.metadata).toString() }).apply()
    }
    fun clear() { prefs.edit().remove("url").remove("servers").remove("selected").remove("updated_at").remove("metadata").remove("subscription_info").remove("profile_title").apply() }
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
