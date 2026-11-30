package com.seyro.vpn

import android.content.Context
import android.content.SharedPreferences

/** Single-process subscription storage. Migrate all legacy fields in one commit. */
internal class SubscriptionStorage(context: Context) {
    private val prefs = context.getSharedPreferences("subscription", Context.MODE_PRIVATE)
    companion object {
        private val lock = Any()
        private val fields = setOf("url", "servers", "selected", "metadata", "subscription_info", "profile_title")
        private const val VERSION = "encrypted_schema"
    }
    private fun migrate() {
        if (prefs.getInt(VERSION, 0) == 1) return
        val editor = prefs.edit()
        for (field in fields) {
            val value = prefs.getString(field, null) ?: continue
            editor.putString(field, SubscriptionCrypto.encrypt(field, value))
        }
        check(editor.putInt(VERSION, 1).commit()) { "Subscription migration failed" }
    }
    fun getString(field: String, fallback: String?): String? = synchronized(lock) {
        require(field in fields)
        runCatching {
            migrate()
            prefs.getString(field, null)?.let { SubscriptionCrypto.decrypt(field, it) } ?: fallback
        }.getOrDefault(fallback)
    }
    fun getLong(field: String, fallback: Long): Long = prefs.getLong(field, fallback)
    fun contains(field: String): Boolean = prefs.contains(field)
    fun write(values: Map<String, String?>, updated: Long? = null) = synchronized(lock) {
        migrate()
        val editor = prefs.edit()
        for ((field, value) in values) {
            require(field in fields)
            if (value == null) editor.remove(field)
            else editor.putString(field, SubscriptionCrypto.encrypt(field, value))
        }
        if (updated != null) editor.putLong("updated_at", updated)
        check(editor.commit()) { "Subscription save failed" }
    }
    fun clear() = synchronized(lock) {
        val editor = prefs.edit()
        fields.forEach { editor.remove(it) }
        check(editor.remove("updated_at").remove(VERSION).commit()) { "Subscription removal failed" }
    }
}
