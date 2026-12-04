package com.seyro.vpn.account

import com.seyro.vpn.resilience.PublicResponse
import com.seyro.vpn.resilience.PublicGetClient
import com.seyro.vpn.resilience.ApiOrigins
import org.junit.Test
import org.junit.Assert.*
import java.io.IOException

class PlanCatalogTest {
    private val plan = """{"id":1,"name":"Test","description":"Trial","duration_days":7,"traffic_limit_bytes":null,"price":"0.00","currency":"RUB","is_trial":true}"""
    private val ready = PublicResponse(200, """{"status":"ready","database":"available"}""")
    @Test fun parsesRealFields() {
        val item = PlanCatalog.parse("[$plan]").single()
        assertEquals("1", item.id)
        assertEquals("0.00", item.price)
        assertEquals(7, item.durationDays)
        assertNull(item.trafficLimitBytes)
        assertTrue(item.trial)
        assertEquals("RUB", item.currency)
        assertEquals("Trial", item.description)
    }
    @Test fun emptyCatalogue() { assertTrue(PlanCatalog.parse("[]").isEmpty()) }
    @Test(expected = IllegalArgumentException::class)
    fun duplicateIdsRejected() { PlanCatalog.parse("[$plan,$plan]") }
    @Test(expected = IOException::class)
    fun unavailableCoreStopsCatalogue() {
        PlanCatalog { path -> assertEquals("/readyz", path); PublicResponse(503, "") }.load()
    }
    @Test fun fallbackLoadsCatalogue() {
        val calls = mutableListOf<String>()
        val client = PublicGetClient(ApiOrigins(listOf("https://primary.example", "https://backup.example"))) { uri ->
            calls.add(uri.host + uri.path)
            if (uri.host == "primary.example") PublicResponse(503, "")
            else if (uri.path == "/readyz") ready else PublicResponse(200, "[$plan]")
        }
        assertEquals(1, PlanCatalog(client::get).load().size)
        assertEquals(listOf("primary.example/readyz", "backup.example/readyz",
            "primary.example/api/v1/plans", "backup.example/api/v1/plans"), calls)
    }
}
