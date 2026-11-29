package com.seyro.vpn

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor

/**
 * VPN lifecycle scaffold. No routes are installed until the native TUN
 * handoff is implemented and verified.
 */
class SeyroVpnService : VpnService() {
    private var tunnel: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Reject all starts until a verified native transport is available.
        stopSelf(startId)
        return START_NOT_STICKY
    }

    @Synchronized
    private fun releaseTunnel() {
        val current = tunnel
        tunnel = null
        current?.close()
    }

    override fun onRevoke() {
        try { releaseTunnel() } finally { stopSelf() }
    }

    override fun onDestroy() {
        try { releaseTunnel() } finally { super.onDestroy() }
    }
}
