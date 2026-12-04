package com.seyro.vpn.resilience
import java.net.URI

class ApiAvailability(origins: ApiOrigins, healthPath: String) {
    private val probe = HttpsHealthProbe(origins, healthPath)
    private val failover = OriginFailover(origins)
    /** Blocking discovery; call on an IO worker. Never sends account credentials. */
    fun discover(): URI? = failover.select(probe::check)
}
