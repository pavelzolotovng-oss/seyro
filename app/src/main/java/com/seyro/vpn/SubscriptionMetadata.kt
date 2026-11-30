package com.seyro.vpn

object SubscriptionMetadata {
    fun read(prefs: android.content.SharedPreferences): org.json.JSONObject =
        runCatching { org.json.JSONObject(prefs.getString("metadata", "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())
    fun intervalMillis(metadata: org.json.JSONObject): Long =
        (metadata.optString("profile-update-interval").toLongOrNull() ?: 1L).coerceIn(1L, 168L) * 3600000L
    fun trustedUrl(value: String): String? = runCatching {
        val uri = java.net.URI(value)
        value.takeIf { uri.scheme.equals("https", true) && uri.userInfo == null &&
            uri.host?.lowercase(java.util.Locale.ROOT) in setOf("seyro.link", "seyro.ru", "sub.seyro.link", "sub.seyro.ru") &&
            uri.port in listOf(-1,443) &&
            uri.host?.lowercase(java.util.Locale.ROOT) in setOf("seyro.link", "seyro.ru") }
    }.getOrNull()
    fun decode(value: String): String = runCatching {
        if (value.startsWith("base64:", true)) String(android.util.Base64.decode(value.substringAfter(':'), android.util.Base64.DEFAULT), Charsets.UTF_8)
        else if (value.any { it.code in 128..255 }) {
            val decoded = String(value.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
            if ('\uFFFD' in decoded) value else decoded
        } else value
    }.getOrDefault("").take(1000)
}
