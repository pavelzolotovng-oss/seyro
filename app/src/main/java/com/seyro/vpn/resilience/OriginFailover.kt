package com.seyro.vpn.resilience

import java.net.URI
import java.io.IOException
import javax.net.ssl.SSLException

class OriginFailover(private val origins: ApiOrigins) {
    /** Probe must use bounded timeouts, no credentials and no redirects. */
    fun select(probe: (URI) -> Boolean): URI? {
        for (origin in origins.candidates) {
            try {
                if (probe(origin)) return origin
            } catch (e: SSLException) {
                throw e
            } catch (e: IOException) {
                // Transport failure only; authentication and writes are never retried here.
            }
        }
        return null
    }
}
