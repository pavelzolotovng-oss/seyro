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
    private val lifecycle by lazy { CoreLifecycle(XrayEngine::running, XrayEngine::stop, { config -> XrayEngine.startTun(config, tun.descriptor()) }, { stopping }) }
    private var ownsCore = false
    private var routingPort = ""
    private var appliedRouting: Pair<Boolean, Boolean>? = null
    private var commandRouting: Pair<Boolean, Boolean>? = null
    private fun readRouting(intent: Intent): Pair<Boolean, Boolean>? =
        if (intent.hasExtra(BYPASS_RU) && intent.hasExtra(BYPASS_LAN))
            intent.getBooleanExtra(BYPASS_RU, true) to intent.getBooleanExtra(BYPASS_LAN, true) else null
    private val routingPrefs by lazy { getSharedPreferences("vpn_settings", MODE_PRIVATE) }
    private val routingListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "bypass_ru" || key == "bypass_lan") {
            runCatching { worker.execute { if (!stopping && ownsCore && commandRouting == null) syncRouting() } }
        }
    }
    private fun syncRouting() {
        val desired = commandRouting ?: (routingPrefs.getBoolean("bypass_ru", true) to routingPrefs.getBoolean("bypass_lan", true))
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
    private val statsWorker = java.util.concurrent.ScheduledThreadPoolExecutor(1, java.util.concurrent.ThreadFactory { task ->
        Thread(task, "seyro-vpn-stats")
    }).apply {
        removeOnCancelPolicy = true
        executeExistingDelayedTasksAfterShutdownPolicy = false
        continueExistingPeriodicTasksAfterShutdownPolicy = false
    }
    private var statsTask: java.util.concurrent.ScheduledFuture<*>? = null
    private val statsPublication = PublicationGate<TrafficStats.Sampler>()
    private fun statsConfig(root: org.json.JSONObject, port: String) {
        root.put("api", org.json.JSONObject().put("tag", "seyro-stats").put("listen", port).put("services", org.json.JSONArray().put("StatsService").put("RoutingService")))
        root.put("stats", org.json.JSONObject())
        root.put("policy", org.json.JSONObject().put("system", org.json.JSONObject().put("statsOutboundUplink", true).put("statsOutboundDownlink", true)))
    }
    private fun startStats(port: String) {
        stopStats()
        val sampler = TrafficStats.Sampler(port)
        statsPublication.activate(sampler)
        statsTask = statsWorker.scheduleWithFixedDelay({
            val value = if (!stopping && currentPhase() == VpnPhase.CONNECTED) runCatching { sampler.sample() }.getOrNull() else null
            statsPublication.publish(sampler) { if (!stopping) TrafficStats.speed.value = value }
        }, 0, 1, java.util.concurrent.TimeUnit.SECONDS)
    }
    private val worker = java.util.concurrent.ScheduledThreadPoolExecutor(1, java.util.concurrent.ThreadFactory { task ->
        Thread(task, "seyro-vpn-worker")
    }).apply {
        removeOnCancelPolicy = true
        executeExistingDelayedTasksAfterShutdownPolicy = false
        continueExistingPeriodicTasksAfterShutdownPolicy = false
    }
    @Volatile private var stopRequested = false
    private val stopping: Boolean get() = stopRequested || commands.isClosed() || currentPhase() == VpnPhase.STOPPING
    private val commands = CommandGate()
    private val probeCancellation = ProbeCancellation()
    private val probeCloseWorker = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "seyro-probe-close")
    }
    private val probeCloseLock = Any()
    private fun cancelProbe() = synchronized(probeCloseLock) {
        probeCancellation.cancel { disconnect -> probeCloseWorker.execute(disconnect) }
    }
    private fun sealProbeCloseWorker() = synchronized(probeCloseLock) {
        cancelProbe()
        probeCloseWorker.shutdown()
    }
    
    private var monitor: java.util.concurrent.ScheduledFuture<*>? = null
    private val recovery = RecoveryPolicy()
    private val networkTasks = DeferredNetworkCheck(worker)
    @Volatile private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null

    companion object {
        val routingStatus = kotlinx.coroutines.flow.MutableStateFlow("")
        val connectedSince = kotlinx.coroutines.flow.MutableStateFlow(0L)
        private val mutableState = kotlinx.coroutines.flow.MutableStateFlow(VpnPhase.DISCONNECTED.label)
        val state: kotlinx.coroutines.flow.StateFlow<String> = mutableState
        private var phase = VpnPhase.DISCONNECTED
        private val phaseLock = Any()
        private fun currentPhase() = synchronized(phaseLock) { phase }
        private fun transition(next: VpnPhase, expected: VpnPhase? = null): Boolean = synchronized(phaseLock) {
            if (expected != null && phase != expected) return@synchronized false
            if (!phase.allows(next)) return@synchronized false
            phase = next
            mutableState.value = next.label
            true
        }
        const val ROUTING = "com.seyro.vpn.ROUTING"
        const val BYPASS_RU = "bypass_ru"
        const val BYPASS_LAN = "bypass_lan"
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
        internal fun isDedicatedVpnProcess(packageName: String, processName: String): Boolean =
            processName == "$packageName:vpn"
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
        if (intent?.action == ROUTING) {
            val desired = readRouting(intent) ?: return START_NOT_STICKY
            if (!stopping && currentPhase() in setOf(VpnPhase.CONNECTED, VpnPhase.UNREACHABLE, VpnPhase.CONNECTING, VpnPhase.SWITCHING)) {
                worker.execute { if (!stopping && ownsCore) { commandRouting = desired; syncRouting() } }
            }
            return START_NOT_STICKY
        }
        if (intent?.action == SWITCH) {
            commands.admit({ !stopping && transition(VpnPhase.SWITCHING) }) {
                worker.execute { readRouting(intent)?.let { commandRouting = it }; switchServer(intent) }
            }
            return START_NOT_STICKY
        }
        if (intent?.action != START) {
            requestStop()
            return START_NOT_STICKY
        }
        commands.admit({ !stopping && transition(VpnPhase.CONNECTING) }) {
        startForeground(ID, notification("Подключение…"))
        startService(Intent(this, VpnSnapshotBridge::class.java))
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
            commandRouting = readRouting(intent)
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
            }) { _ ->
                ownsCore = true
                Diagnostics.record(this, Diagnostics.Event.TUN_START)
                lifecycle.start(config)
            }
            if (!stopping) {
                if (!transition(VpnPhase.CORE_STARTED)) return@execute
                Diagnostics.record(this, Diagnostics.Event.VPN_OK)
                getSystemService(NotificationManager::class.java).notify(ID, notification("Ядро запущено"))
                var currentConfig = config
                var reachable = TunnelProbe.check(this, probeCancellation) { stopping }
                val alternate = intent.getStringExtra(FALLBACK)
                if (!reachable && !stopping && alternate != null) {
                    Diagnostics.record(this, Diagnostics.Event.TRAFFIC_FAIL)
                    Diagnostics.record(this, Diagnostics.Event.FALLBACK)
                    val replacement = org.json.JSONObject(alternate)
                    replacement.put("env", org.json.JSONObject(env.toString()))
                    statsConfig(replacement, statsPort)
                    currentConfig = replacement.toString()
                    if (lifecycle.restart(currentConfig)) {
                        if (!stopping) reachable = TunnelProbe.check(this, probeCancellation) { stopping }
                    }
                }
                if (!reachable && !stopping && intent.getBooleanExtra(RECONNECT, true)) {
                    Diagnostics.record(this, Diagnostics.Event.RECONNECT)
                    // Keep the Android tunnel established during the bounded retry.
                    if (lifecycle.restart(currentConfig)) {
                        if (!stopping) reachable = TunnelProbe.check(this, probeCancellation) { stopping }
                    }
                }
                if (!stopping) {
                    val status = if (reachable) VpnPhase.CONNECTED else VpnPhase.UNREACHABLE
                    Diagnostics.record(this, if (reachable) Diagnostics.Event.TRAFFIC_OK else Diagnostics.Event.TRAFFIC_FAIL)
                    if (reachable && connectedSince.value == 0L) connectedSince.value = android.os.SystemClock.elapsedRealtime()
                    if (!reachable) connectedSince.value = 0L
                    if (!transition(status, VpnPhase.CORE_STARTED)) return@execute
                    getSystemService(NotificationManager::class.java).notify(ID, notification(status.label))
                    syncRouting()
                    startStats(statsPort)
                    startMonitor(currentConfig, intent.getBooleanExtra(RECONNECT, true), if (alternate == null || currentConfig == config) alternate else config)
                }
            }
        } catch (failure: Throwable) {
            Diagnostics.record(this, Diagnostics.Event.VPN_FAIL)
            Log.e("SeyroVpnService", "VPN startup failed: " + failure.javaClass.simpleName)
            finishWithError()
        }
        }
        }
        return START_NOT_STICKY
    }

    private var monitoredConfig: String? = null
    private var monitoredAlternate: String? = null

    private fun switchServer(intent: Intent) {
        if (stopping) return
        val previous = monitoredConfig
        val previousAlternate = monitoredAlternate
        val previousLink = intent.getStringExtra("previous_link")
        try {
            val root = org.json.JSONObject(requireNotNull(intent.getStringExtra(CONFIG)))
            val geo = GeoAssets.prepare(this)
            val env = root.optJSONObject("env") ?: org.json.JSONObject()
            env.put("xray.location.asset", geo.absolutePath)
            root.put("env", env)
            statsConfig(root, routingPort)
            stopBackgroundTasks()
            val primaryConfig = root.toString()
            var config = primaryConfig
            if (!lifecycle.restart(config)) return
            appliedRouting = null
            syncRouting()
            var reachable = TunnelProbe.check(this, probeCancellation) { stopping }
            val alternate = intent.getStringExtra(FALLBACK)
            if (!reachable && !stopping && alternate != null) {
                val replacement = org.json.JSONObject(alternate)
                replacement.put("env", env)
                statsConfig(replacement, routingPort)
                config = replacement.toString()
                if (!lifecycle.restart(config)) return
                appliedRouting = null
                syncRouting()
                reachable = TunnelProbe.check(this, probeCancellation) { stopping }
            }
            if (stopping) return
            if (!reachable) error("New server unreachable")
            recovery.resetFailures()
            val status = if (reachable) VpnPhase.CONNECTED else VpnPhase.UNREACHABLE
            if (reachable) connectedSince.value = android.os.SystemClock.elapsedRealtime()
            if (!transition(status, VpnPhase.SWITCHING)) return
            getSystemService(NotificationManager::class.java).notify(ID, notification(status.label))
            startStats(routingPort)
            startMonitor(config, intent.getBooleanExtra(RECONNECT, true), if (alternate == null || config == primaryConfig) alternate else primaryConfig)
        } catch (failure: Exception) {
            Diagnostics.detail(this, "Server switch: " + failure.javaClass.simpleName)
            if (!stopping && previous != null) {
                val restored = runCatching {
                    if (!lifecycle.restart(previous)) return@runCatching false
                    appliedRouting = null
                    syncRouting()
                    val reachable = TunnelProbe.check(this, probeCancellation) { stopping }
                    if (stopping) return@runCatching false
                    previousLink?.let { runCatching { ServerStore(this).select(it) } }
                    val status = if (reachable) VpnPhase.CONNECTED else VpnPhase.UNREACHABLE
                    if (!transition(status, VpnPhase.SWITCHING)) return@runCatching false
                    if (reachable) connectedSince.value = android.os.SystemClock.elapsedRealtime()
                    getSystemService(NotificationManager::class.java).notify(ID, notification(status.label))
                    startStats(routingPort)
                    startMonitor(previous, intent.getBooleanExtra(RECONNECT, true), previousAlternate)
                    true
                }.getOrDefault(false)
                if (restored) return
            }
            finishWithError()
        }
    }

    private fun startMonitor(config: String, reconnect: Boolean, alternate: String? = null) {
        stopMonitor()
        monitoredConfig = config
        monitoredAlternate = alternate
        val tick = Runnable {
            val initialPhase = currentPhase()
            if (!stopping && initialPhase in setOf(VpnPhase.CONNECTED, VpnPhase.UNREACHABLE)) {
                try {
                    val connectivity = getSystemService(android.net.ConnectivityManager::class.java)
                    val physical = connectivity.allNetworks.filter { network ->
                        val caps = connectivity.getNetworkCapabilities(network)
                        caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    }
                    // Only use an unambiguous physical network; do not guess during overlap.
                    recovery.observeNetwork(physical.singleOrNull()?.networkHandle)
                    var reachable = XrayEngine.running() && TunnelProbe.check(this, probeCancellation) { stopping }
                    if (currentPhase() == initialPhase && recovery.shouldRetry(reachable, reconnect, stopping, android.os.SystemClock.elapsedRealtime())) {
                        Diagnostics.record(this, Diagnostics.Event.RECONNECT)
                        if (monitoredAlternate != null) Diagnostics.record(this, Diagnostics.Event.FALLBACK)
                        val plan = TransportRecovery(requireNotNull(monitoredConfig), monitoredAlternate)
                        if (plan.restart(lifecycle) { stopping || currentPhase() != initialPhase }) {
                            monitoredConfig = plan.active
                            monitoredAlternate = plan.alternate
                            appliedRouting = null
                            syncRouting()
                            if (!stopping) reachable = TunnelProbe.check(this, probeCancellation) { stopping }
                        }
                        if (reachable) recovery.resetFailures()
                    }
                    if (!stopping && currentPhase() == initialPhase) {
                        val status = if (reachable) VpnPhase.CONNECTED else VpnPhase.UNREACHABLE
                        if (reachable && connectedSince.value == 0L) connectedSince.value = android.os.SystemClock.elapsedRealtime()
                        if (!reachable) connectedSince.value = 0L
                        if (currentPhase() != status) {
                            Diagnostics.record(this, if (reachable) Diagnostics.Event.TRAFFIC_OK else Diagnostics.Event.TRAFFIC_FAIL)
                            if (!transition(status, initialPhase)) return@Runnable
                            getSystemService(NotificationManager::class.java).notify(ID, notification(status.label))
                        }
                    }
                } catch (failure: Exception) {
                    // Do not reuse a potentially invalid descriptor after a native failure.
                    if (!stopping) {
                        Diagnostics.record(this, Diagnostics.Event.VPN_FAIL)
                        finishWithError()
                    }
                }
            }
        }
        monitor = worker.scheduleWithFixedDelay(tick, 30, 30, java.util.concurrent.TimeUnit.SECONDS)
        val manager = getSystemService(android.net.ConnectivityManager::class.java)
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            private val validation = mutableMapOf<android.net.Network, Boolean>()
            private fun changed() {
                if (stopping || networkCallback !== this) return
                networkTasks.schedule(this) {
                    if (!stopping && networkCallback === this) tick.run()
                }
            }
            override fun onAvailable(network: android.net.Network) = changed()
            override fun onLost(network: android.net.Network) {
                validation.remove(network)
                changed()
            }
            override fun onCapabilitiesChanged(network: android.net.Network, capabilities: android.net.NetworkCapabilities) {
                val validated = capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val previous = validation.put(network, validated)
                if (previous != validated) changed()
            }
        }
        val request = android.net.NetworkRequest.Builder()
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        try {
            networkTasks.activate(callback)
            networkCallback = callback
            manager.registerNetworkCallback(request, callback)
        } catch (_: Exception) {
            networkCallback = null
            networkTasks.clear()
            Log.w("SeyroVpnService", "Network callback unavailable; periodic monitoring retained")
        }
    }

    private fun stopStats() {
        val oldTask = statsTask
        statsTask = null
        val oldSampler = statsPublication.clear { TrafficStats.speed.value = null }
        try {
            oldTask?.cancel(true)
        } finally {
            try {
                oldSampler?.close()
            } finally {
                TrafficStats.speed.value = null
            }
        }
    }

    private fun stopMonitor() {
        monitor?.cancel(false)
        monitor = null
        val oldCallback = networkCallback
        networkCallback = null
        networkTasks.clear()
        oldCallback?.let {
            runCatching { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        }
    }

    private fun stopBackgroundTasks() {
        try {
            stopMonitor()
        } finally {
            try {
                stopStats()
            } finally {
                connectedSince.value = 0L
                TunnelProbe.latencyMs.value = null
            }
        }
    }

    @Volatile private var cleanupFailed = false
    private val cleanup = CleanupOnce()

    private fun shutdown() = cleanup.run { releaseResources() }

    private fun releaseResources() {
        runCatching { routingPrefs.unregisterOnSharedPreferenceChangeListener(routingListener) }.onFailure { Log.e("SeyroVpnService", "Routing listener cleanup failed", it) }
        routingPort = ""
        appliedRouting = null
        routingStatus.value = ""
        runCatching { stopBackgroundTasks() }.onFailure { cleanupFailed = true; Log.e("SeyroVpnService", "Background cleanup failed", it) }
        if (ownsCore) {
            val stopped = runCatching {
                lifecycle.stop()
                !XrayEngine.running()
            }.getOrDefault(false)
            if (!stopped) {
                Diagnostics.detail(this, "Core stop failed; terminating VPN process")
                android.os.Process.killProcess(android.os.Process.myPid())
                return
            }
            ownsCore = false
        }
        protector?.let { runCatching { it.resetDns() }.onFailure { cleanupFailed = true; Diagnostics.detail(this, "Native DNS reset failed") } }
        protector = null
        runCatching { tun.close() }.onFailure { cleanupFailed = true; Log.e("SeyroVpnService", "TUN close failed", it) }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun finishWithError() {
        val reportError = !stopping
        stopRequested = true
        cancelProbe()
        shutdown()
        if (reportError) transition(VpnPhase.ERROR)
        stopSelf()
    }

    private fun requestStop() {
        commands.stop({ !stopping && transition(VpnPhase.STOPPING) }) {
        stopRequested = true
        cancelProbe()
        worker.execute {
            try {
                shutdown()
                if (cleanupFailed) {
                    Diagnostics.detail(this, "STOP cleanup incomplete")
                    transition(VpnPhase.ERROR)
                } else {
                    Diagnostics.record(this, Diagnostics.Event.VPN_STOP)
                    Log.i("SeyroVpnService", "STOP resources released")
                }
            } finally {
                stopSelf()
            }
        }
    }

    }

    override fun onRevoke() { requestStop() }

    override fun onDestroy() {
        if (!commands.destroy {
        stopRequested = true
        cancelProbe()
        if (currentPhase() != VpnPhase.ERROR) transition(VpnPhase.STOPPING)
        worker.execute {
            try {
                shutdown()
                sealProbeCloseWorker()
                statsWorker.shutdownNow()
                check(statsWorker.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)) { "Stats executor did not terminate" }
                Log.i("SeyroVpnService", "onDestroy cleanup completed")
            } finally {
                sealProbeCloseWorker()
                statsWorker.shutdownNow()
                worker.shutdown()
            }
        }
        }) return
        Thread({
            val workerStopped = worker.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)
            val statsStopped = statsWorker.isTerminated
            val probeStopped = probeCloseWorker.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)
            if (cleanupFailed || !workerStopped || !statsStopped || !probeStopped) {
                Log.e("SeyroVpnService", "VPN cleanup failed: resources=$cleanupFailed worker=$workerStopped stats=$statsStopped probe=$probeStopped")
                transition(VpnPhase.ERROR)
            } else if (currentPhase() != VpnPhase.ERROR) {
                transition(VpnPhase.STOPPING)
                transition(VpnPhase.DISCONNECTED)
                // Only a dedicated VPN process may be terminated after a normal STOP.
                // Never terminate the UI process; require completed native and executor cleanup.
                if (android.os.Build.VERSION.SDK_INT >= 28 &&
                    isDedicatedVpnProcess(packageName, android.app.Application.getProcessName())) {
                    if (!XrayEngine.running()) {
                        val descriptors = checkNotNull(java.io.File("/proc/self/fd").listFiles())
                        val targets = descriptors.mapNotNull { runCatching { android.system.Os.readlink(it.path) }.getOrNull() }
                        val tunCount = targets.count { it.substringAfterLast('/') == "tun" }
                        val sockets = targets.count { it.startsWith("socket:[") }
                        val memory = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }
                        Log.i("SeyroVpnService", "SEYRO_PRE_EXIT,pid=${android.os.Process.myPid()},fd=${descriptors.size},tun=$tunCount,sockets=$sockets,threads=${java.io.File("/proc/self/task").list()?.size ?: -1},pssKiB=${memory.totalPss}")
                        if (tunCount != 0) {
                            Log.e("SeyroVpnService", "Refusing normal PID termination: TUN retained")
                            transition(VpnPhase.ERROR)
                            return@Thread
                        }
                        Log.i("SeyroVpnService", "Dedicated VPN process cleanup completed; terminating PID=${android.os.Process.myPid()}")
                        val taskOwners = org.json.JSONArray()
                        checkNotNull(java.io.File("/proc/self/task").listFiles()).forEach { task ->
                            taskOwners.put(org.json.JSONObject().apply {
                                put("tid", task.name)
                                put("name", runCatching { java.io.File(task, "comm").readText().trim() }.getOrDefault("unavailable"))
                                put("wait", runCatching { java.io.File(task, "wchan").readText().trim() }.getOrDefault("unavailable"))
                            })
                        }
                        val javaOwners = org.json.JSONArray()
                        Thread.getAllStackTraces().forEach { (thread, stack) ->
                            javaOwners.put(org.json.JSONObject().apply {
                                put("name", thread.name)
                                put("state", thread.state.name)
                                put("stack", org.json.JSONArray(stack.map { it.toString() }))
                            })
                        }
                        val snapshot = org.json.JSONObject().apply {
                            put("threadOwners", taskOwners)
                            put("javaThreadOwners", javaOwners)
                            put("goRuntime", runCatching {
                                Class.forName("libXray.LibXray").getMethod("nativeRuntimeSnapshot").invoke(null) as String
                            }.getOrElse { "unavailable: ${it.javaClass.simpleName}" })
                            put("pid", android.os.Process.myPid())
                            put("processStartedAt", android.os.Process.getStartElapsedRealtime())
                            put("fd", descriptors.size)
                            put("tun", tunCount)
                            put("threads", checkNotNull(java.io.File("/proc/self/task").list()).size)
                            put("javaKiB", (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1024)
                            put("nativeKiB", android.os.Debug.getNativeHeapAllocatedSize() / 1024)
                            put("pssKiB", memory.totalPss)
                            put("sockets", org.json.JSONArray(targets.filter { it.startsWith("socket:[") }))
                        }
                        val atomic = android.util.AtomicFile(java.io.File(filesDir, "vpn-pre-exit.json"))
                        val output = atomic.startWrite()
                        try {
                            output.write(snapshot.toString().toByteArray(Charsets.UTF_8))
                            atomic.finishWrite(output)
                        } catch (failure: Exception) {
                            atomic.failWrite(output)
                            Log.e("SeyroVpnService", "Pre-exit snapshot failed", failure)
                            return@Thread
                        }
                        android.os.Process.killProcess(android.os.Process.myPid())
                    } else {
                        Log.e("SeyroVpnService", "Refusing normal PID termination: Xray still running")
                    }
                }
            }
        }, "seyro-stop-join").start()
        stopService(Intent(this, VpnSnapshotBridge::class.java))
        Log.i("SeyroVpnService", "onDestroy callback received")
        super.onDestroy()
    }
}
