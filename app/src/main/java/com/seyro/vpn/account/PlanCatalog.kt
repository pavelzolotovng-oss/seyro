package com.seyro.vpn.account

import com.seyro.vpn.resilience.ApiOrigins
import com.seyro.vpn.resilience.PublicGetClient
import com.seyro.vpn.resilience.PublicResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal

class PlanCatalog(private val get: (String) -> PublicResponse = PublicGetClient(
    ApiOrigins(listOf("https://seyro.link", "https://seyro.ru"))
)::get) {
    fun load(): List<AccountTariff> {
        val ready = get("/readyz")
        if (ready.status != 200) throw IOException("CORE unavailable")
        val state = JSONObject(ready.body)
        if (state.optString("status") != "ready" || state.optString("database") != "available")
            throw IOException("CORE not ready")
        val response = get("/api/v1/plans")
        if (response.status != 200) throw IOException("Catalogue unavailable")
        return parse(response.body)
    }

    companion object {
        fun parse(body: String): List<AccountTariff> {
            val rows = JSONArray(body)
            val ids = mutableSetOf<Long>()
            return List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                val id = row.getLong("id")
                val days = row.getInt("duration_days")
                val bytes = if (row.isNull("traffic_limit_bytes")) null else row.getLong("traffic_limit_bytes")
                val price = row.getString("price")
                require(id > 0 && ids.add(id) && days > 0 && (bytes == null || bytes >= 0))
                require(BigDecimal(price).signum() >= 0)
                AccountTariff(id.toString(), row.getString("name"), row.getBoolean("is_trial"),
                    row.optString("description", ""), days, bytes, price, row.getString("currency"))
            }
        }
    }
}
