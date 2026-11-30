package com.seyro.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.util.Log

class SeyroVpnService : VpnService() {
    private val tun by lazy { TunController(this) }
    private var protector: SocketProtector? = null
    private var ownsCore = false
    private var routingPort = ""
    private var appliedRouting: Pair<Boolean, Boolean>? = null
    private val routingPrefs by lazy { getSharedPreferences("vpn_settings", MODE_PRIVATE) }
    private val routingListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "bypass_ru" || key == "bypass_lan") {
            runCatching { worker.execute { if (!stopping && ownsCore) syncRouting() } }
        }
    }
    private fun syncRouting() {
        val desired = routingPrefs.getBoolean("bypass_ru", true) to routingPrefs.getBoolean("bypass_lan", true)
        if (routingPort.isEmpty() || desired == appliedRouting) return
        routingStatus.value = "Применение маршрутизации…"
        try {
            HotRouting.apply(routingPort, desired.first, desired.second)
            appliedRouting = desired
            routingStatus.value = "Маршрутизация применена"
            Diagnostics.detail(this, "Hot routing: OK")
        } catch (failure: Exception) {
            routingStatus.value = "Не удалось применить маршрутизацию; переподключите VPN"
            Diagnostics.detail(this, "Hot routing: " + failure.javaClass.simpleName)
        }
    }
    private val statsWorker = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    private var statsTask: java.util.concurrent.ScheduledFuture<*>? = null
    @Volatile private var statsSampler: TrafficStats.Sampler? = null
    private fun statsConfig(root: org.json.JSONObject, port: String) {
        root.put("api", org.json.JSONObject().put("tag", "seyro-stats").put("listen", port).put("services", org.json.JSONArray().put("StatsService").put("RoutingService")))
        root.put("stats", org.json.JSONObject())
        root.put("policy", org.json.JSONObject().put("system", org.json.JSONObject().put("statsOutboundUplink", true).put("statsOutboundDownlink", true)))
    }
    private fun startStats(port: String) {
        val sampler = TrafficStats.Sampler(port)
        statsSampler = sampler
        statsTask = statsWorker.scheduleWithFixedDelay({
            val value = if (!stopping && state.value == "Подключено") runCatching { sampler.sample() }.getOrNull() else null
            if (!stopping && statsSampler === sampler) TrafficStats.speed.value = value
        }, 0, 1, java.util.concurrent.TimeUnit.SECONDS)
    }
    private val worker = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    @Volatile private var stopping = false
    private var monitor: java.util.concurrent.ScheduledFuture<*>? = null
    private val recovery = RecoveryPolicy()
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null
    private val networkCheckPending = java.util.concurrent.atomic.AtomicBoolean(false)

    companion object {
        val routingStatus = kotlinx.coroutines.flow.MutableStateFlow("")
        val connectedSince = kotlinx.coroutines.flow.MutableStateFlow(0L)
        val state = kotlinx.coroutines.flow.MutableStateFlow("Не подключено")
        const val START = "com.seyro.vpn.START"
        const val SWITCH = "com.seyro.vpn.SWITCH"
        const val STOP = "com.seyro.vpn.STOP"
        const val CONFIG = "xray_config"
        const val FALLBACK = "fallback_config"
        const val RECONNECT = "reconnect"
        const val MTU = "mtu"
        const val DNS = "dns"
        const val EXCLUDED = "excluded_apps"
        private const val CHANNEL = "seyro_vpn"
        private const val ID = 42
    }

    private fun notification(status: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "SEYRO VPN", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, SeyroVpnService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("SEYRO VPN")
            .setContentText(status)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Отключить", stop).build())
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == SWITCH) {
            if (!stopping && state.value in listOf("Подключено", "VPN: нет ответа")) {
                state.value = "Переключение сервера…"
                worker.execute { switchServer(intent) }
            }
            return START_NOT_STICKY
        }
        if (intent?.action != START) {
            requestStop()
            return START_NOT_STICKY
        }
        if (state.value in listOf("Подключение…", "Ядро запущено", "Подключено", "VPN: нет ответа") || stopping) return START_NOT_STICKY
        startForeground(ID, notification("Подключение…"))
        state.value = "Подключение…"
        Diagnostics.record(this, Diagnostics.Event.VPN_START)
        worker.execute {
        try {
            check(!stopping)
            check(prepare(this) == null) { "VPN permission required" }
            val root = org.json.JSONObject(requireNotNull(intent.getStringExtra(CONFIG)))
            val geo = GeoAssets.prepare(this)
            XrayEngine.verifyGeo(geo)
            Diagnostics.record(this, Diagnostics.Event.GEO_OK)
            val env = root.optJSONObject("env") ?: org.json.JSONObject()
            env.put("xray.location.asset", geo.absolutePath)
            root.put("env", env)
            val statsPort = java.io.File(cacheDir, "grpc-" + java.util.UUID.randomUUID().toString().take(12)).absolutePath
            statsConfig(root, statsPort)
            routingPort = statsPort
            routingPrefs.registerOnSharedPreferenceChangeListener(routingListener)
            val config = root.toString()
            val mtu = intent.getIntExtra(MTU, 1500)
            require(mtu in listOf(1280, 1400, 1500))
            val dns = intent.getStringExtra(DNS) ?: "1.1.1.1"
            require(dns in listOf("1.1.1.1", "8.8.8.8"))
            val profileDns = root.optJSONObject("dns")?.optJSONArray("servers")
            val dnsServers = (0 until (profileDns?.length() ?: 0)).mapNotNull { index ->
                val entry = profileDns?.opt(index)
                val address = if (entry is org.json.JSONObject) entry.optString("address") else entry as? String
                address?.takeIf { android.net.InetAddresses.isNumericAddress(it) }
            }.distinct().take(4).ifEmpty { listOf(dns) }
            Diagnostics.detail(this, "DNS Android: " + dnsServers.joinToString(", "))
            val excluded = intent.getStringArrayListExtra(EXCLUDED).orEmpty()
            check(!XrayEngine.running())
            protector = SocketProtector(this).also { it.register() }
            protector?.configureDns(dnsServers.first())
            tun.establish(mtu, {
                addAddress("10.77.0.2", 30)
                addRoute("0.0.0.0", 0)
                dnsServers.forEach { addDnsServer(it) }
                for (pkg in excluded.distinct()) {
                    if (pkg == packageName) continue
                    try { addDisallowedApplication(pkg) }
                    catch (_: android.content.pm.PackageManager.NameNotFoundException) { /* App removed since selection. */ }
                }
                addAddress("fd77::2", 64)
                addRoute("::", 0)
            }) { fd ->
                ownsCore = true
                Diagnostics.record(this, Diagnostics.Event.TUN_START)
                XrayEngine.startTun(config, fd)
            }
            if (!stopping) {
                state.value = "Ядро запущено"
                Diagnostics.record(this, Diagnostics.Event.VPN_OK)
                getSystemService(NotificationManager::class.java).notify(ID, notification("Ядро запущено"))
                var currentConfig = config
                var reachable = TunnelProbe.check(this) { stopping }
                val alternate = intent.getStringExtra(FALLBACK)
                if (!reachable && !stopping && alternate != null) {
                    Diagnostics.record(this, Diagnostics.Event.TRAFFIC_FAIL)
                    Diagnostics.record(this, Diagnostics.Event.FALLBACK)
                    val replacement = org.json.JSONObject(alternate)
                    replacement.put("env", org.json.JSONObject(env.toString()))
                    statsConfig(replacement, statsPort)
                    XrayEngine.stop()
                    if (!stopping) {
                        currentConfig = replacement.toString()
                        XrayEngine.startTun(currentConfig, tun.descriptor())
                        if (!stopping) reachable = TunnelProbe.check(this) { stopping }
                    }
                }
                if (!reachable && !stopping && intent.getBooleanExtra(RECONNECT, true)) {
                    Diagnostics.record(this, Diagnostics.Event.RECONNECT)
                    // Keep the Android tunnel established during the bounded retry.
                    if (XrayEngine.running()) XrayEngine.stop()
                    if (!stopping) {
                        XrayEngine.startTun(currentConfig, tun.descriptor())
                        if (!stopping) reachable = TunnelProbe.check(this) { stopping }
                    }
                }
                if (!stopping) {
                    val status = if (reachable) "Подключено" else "VPN: нет ответа"
                    Diagnostics.record(this, if (reachable) Diagnostics.Event.TRAFFIC_OK else Diagnostics.Event.TRAFFIC_FAIL)
                    if (reachable && connectedSince.value == 0L) connectedSince.value = android.os.SystemClock.elapsedRealtime()
                    if (!reachable) connectedSince.value = 0L
                    state.value = status
                    getSystemService(NotificationManager::class.java).notify(ID, notification(status))
                    syncRouting()
                    startStats(statsPort)
                    startMonitor(currentConfig, intent.getBooleanExtra(RECONNECT, true))
                }
            }
        } catch (failure: Throwable) {
            Diagnostics.record(this, Diagnostics.Event.VPN_FAIL)
            Log.e("SeyroVpnService", "VPN startup failed: " + failure.javaClass.simpleName)
            shutdown()
            if (!stopping) state.value = "Ошибка запуска VPN"
            stopSelf()
        }
        }
        return START_NOT_STICKY
    }

    private var monitoredConfig: String? = null

    private fun switchServer(intent: Intent) {
        if (stopping) return
        val previous = monitoredConfig
        val previousLink = intent.getStringExtra("previous_link")
        try {
            val root = org.json.JSONObject(requireNotNull(intent.getStringExtra(CONFIG)))
            val geo = GeoAssets.prepare(this)
            val env = root.optJSONObject("env") ?: org.json.JSONObject()
            env.put("xray.location.asset", geo.absolutePath)
            root.put("env", env)
            statsConfig(root, routingPort)
            monitor?.cancel(false)
            networkCallback?.let { runCatching { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
            networkCallback = null
            statsTask?.cancel(true)
            val previousSampler = statsSampler
            statsSampler = null
            previousSampler?.close()
            TrafficStats.speed.value = null
            TunnelProbe.latencyMs.value = null
            connectedSince.value = 0L
            if (XrayEngine.running()) XrayEngine.stop()
            if (stopping) return
            var config = root.toString()
            XrayEngine.startTun(config, tun.descriptor())
            appliedRouting = null
            syncRouting()
            var reachable = TunnelProbe.check(this) { stopping }
            val alternate = intent.getStringExtra(FALLBACK)
            if (!reachable && !stopping && alternate != null) {
                val replacement = org.json.JSONObject(alternate)
                replacement.put("env", env)
                statsConfig(replacement, routingPort)
                XrayEngine.stop()
                if (stopping) return
                config = replacement.toString()
                XrayEngine.startTun(config, tun.descriptor())
                appliedRouting = null
                syncRouting()
                reachable = TunnelProbe.check(this) { stopping }
            }
            if (stopping) return
            if (!reachable) error("New server unreachable")
            recovery.resetFailures()
            val status = if (reachable) "Подключено" else "VPN: нет ответа"
            if (reachable) connectedSince.value = android.os.SystemClock.elapsedRealtime()
            state.value = status
            getSystemService(NotificationManager::class.java).notify(ID, notification(status))
            startStats(routingPort)
            startMonitor(config, intent.getBooleanExtra(RECONNECT, true))
        } catch (failure: Exception) {
            Diagnostics.detail(this, "Server switch: " + failure.javaClass.simpleName)
            if (!stopping && previous != null) {
                val restored = runCatching {
                    if (XrayEngine.running()) XrayEngine.stop()
                    XrayEngine.startTun(previous, tun.descriptor())
                    appliedRouting = null
                    syncRouting()
                    val reachable = TunnelProbe.check(this) { stopping }
                    if (stopping) return@runCatching false
                    previousLink?.let { runCatching { ServerStore(this).select(it) } }
                    val status = if (reachable) "Подключено" else "VPN: нет ответа"
                    state.value = status
                    if (reachable) connectedSince.value = android.os.SystemClock.elapsedRealtime()
                    getSystemService(NotificationManager::class.java).notify(ID, notification(status))
                    startStats(routingPort)
                    startMonitor(previous, intent.getBooleanExtra(RECONNECT, true))
                    true
                }.getOrDefault(false)
                if (restored) return
            }
            shutdown()
            if (!stopping) state.value = "Ошибка запуска VPN"
            stopSelf()
        }
    }

    private fun startMonitor(config: String, reconnect: Boolean) {
        monitoredConfig = config
        monitor?.cancel(false)
        val tick = Runnable {
            if (!stopping) {
                try {
                    var reachable = XrayEngine.running() && TunnelProbe.check(this) { stopping }
                    if (recovery.shouldRetry(reachable, reconnect, stopping, android.os.SystemClock.elapsedRealtime())) {
                        Diagnostics.record(this, Diagnostics.Event.RECONNECT)
                        if (XrayEngine.running()) XrayEngine.stop()
                        if (!stopping) {
                            XrayEngine.startTun(config, tun.descriptor())
                            appliedRouting = null
                            syncRouting()
                            if (!stopping) reachable = TunnelProbe.check(this) { stopping }
                        }
                        if (reachable) recovery.resetFailures()
                    }
                    if (!stopping) {
                        val status = if (reachable) "Подключено" else "VPN: нет ответа"
                        if (reachable && connectedSince.value == 0L) connectedSince.value = android.os.SystemClock.elapsedRealtime()
                        if (!reachable) connectedSince.value = 0L
                        if (state.value != status) {
                            Diagnostics.record(this, if (reachable) Diagnostics.Event.TRAFFIC_OK else Diagnostics.Event.TRAFFIC_FAIL)
                            state.value = status
                            getSystemService(NotificationManager::class.java).notify(ID, notification(status))
                        }
                    }
                } catch (failure: Exception) {
                    // Do not reuse a potentially invalid descriptor after a native failure.
                    if (!stopping) {
                        Diagnostics.record(this, Diagnostics.Event.VPN_FAIL)
                        stopping = true
                        shutdown()
                        state.value = "Ошибка запуска VPN"
                        stopSelf()
                    }
                }
            }
        }
        monitor = worker.scheduleWithFixedDelay(tick, 30, 30, java.util.concurrent.TimeUnit.SECONDS)
        val manager = getSystemService(android.net.ConnectivityManager::class.java)
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            private fun changed() {
                if (stopping || !networkCheckPending.compareAndSet(false, true)) return
                try {
                    worker.schedule({
                        networkCheckPending.set(false)
                        if (!stopping && networkCallback === this) tick.run()
                    }, 3, java.util.concurrent.TimeUnit.SECONDS)
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    networkCheckPending.set(false)
                }
            }
            override fun onAvailable(network: android.net.Network) = changed()
            override fun onLost(network: android.net.Network) = changed()
        }
        val request = android.net.NetworkRequest.Builder()
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        try {
            manager.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (_: Exception) {
            Log.w("SeyroVpnService", "Network callback unavailable; periodic monitoring retained")
        }
    }

    private fun shutdown() {
        routingPrefs.unregisterOnSharedPreferenceChangeListener(routingListener)
        routingPort = ""
        appliedRouting = null
        routingStatus.value = ""
        statsTask?.cancel(true)
        statsTask = null
        val previousSampler = statsSampler
        statsSampler = null
        previousSampler?.close()
        TrafficStats.speed.value = null
        connectedSince.value = 0L
        TunnelProbe.latencyMs.value = null
        networkCallback?.let { callback ->
            runCatching { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(callback) }
        }
        networkCallback = null
        monitor?.cancel(false)
        monitor = null
        if (ownsCore) {
            val stopped = runCatching {
                if (XrayEngine.running()) XrayEngine.stop()
                !XrayEngine.running()
            }.getOrDefault(false)
            if (!stopped) {
                Diagnostics.detail(this, "Core stop failed; terminating VPN process")
                android.os.Process.killProcess(android.os.Process.myPid())
                return
            }
            ownsCore = false
        }
        protector?.let { runCatching { it.resetDns() }.onFailure { Diagnostics.detail(this, "Native DNS reset failed") } }
        protector = null
        runCatching { tun.close() }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun requestStop() {
        if (stopping) return
        stopping = true
        state.value = "Отключение…"
        worker.execute {
            shutdown()
            state.value = "Не подключено"
            Diagnostics.record(this, Diagnostics.Event.VPN_STOP)
            stopSelf()
        }
    }

    override fun onRevoke() { requestStop() }

    override fun onDestroy() {
        stopping = true
        worker.execute {
            shutdown()
            if (state.value != "Ошибка запуска VPN") state.value = "Не подключено"
        }
        worker.shutdown()
        statsWorker.shutdownNow()
        super.onDestroy()
    }
}
