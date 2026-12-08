package com.seyro.vpn

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.seyro.vpn.updates.*
import java.io.File


// Stylized, offline continent silhouettes in normalized equirectangular coordinates.
private val worldShapes = listOf(
 floatArrayOf(0.04f,0.23f,0.12f,0.13f,0.25f,0.16f,0.31f,0.27f,0.25f,0.38f,0.21f,0.40f,0.19f,0.52f,0.15f,0.43f,0.09f,0.36f),
 floatArrayOf(0.22f,0.48f,0.31f,0.52f,0.36f,0.62f,0.30f,0.78f,0.25f,0.91f,0.23f,0.74f,0.19f,0.59f),
 floatArrayOf(0.30f,0.10f,0.39f,0.08f,0.37f,0.23f,0.32f,0.26f),
 floatArrayOf(0.43f,0.27f,0.49f,0.18f,0.56f,0.22f,0.60f,0.34f,0.51f,0.40f,0.43f,0.36f),
 floatArrayOf(0.43f,0.41f,0.54f,0.38f,0.61f,0.48f,0.55f,0.69f,0.50f,0.80f,0.45f,0.63f,0.40f,0.51f),
 floatArrayOf(0.55f,0.22f,0.66f,0.12f,0.84f,0.14f,0.96f,0.23f,0.89f,0.36f,0.82f,0.39f,0.79f,0.52f,0.73f,0.46f,0.69f,0.59f,0.64f,0.44f,0.58f,0.39f),
 floatArrayOf(0.76f,0.59f,0.86f,0.62f,0.88f,0.67f,0.79f,0.65f),
 floatArrayOf(0.79f,0.72f,0.88f,0.67f,0.94f,0.76f,0.92f,0.85f,0.80f,0.84f)
)
private fun insideWorld(x: Float, y: Float, p: FloatArray): Boolean {
 var inside = false
 var j = p.size - 2
 for (i in p.indices step 2) {
  if ((p[i+1] > y) != (p[j+1] > y) && x < (p[j]-p[i])*(y-p[i+1])/(p[j+1]-p[i+1])+p[i]) inside = !inside
  j = i
 }
 return inside
}
private val worldDots = (0..100).flatMap { x -> (0..50).mapNotNull { y ->
 val px = x / 100f
 val py = y / 50f
 if (worldShapes.any { insideWorld(px, py, it) }) Offset(px, py) else null
} }

object CoreEndpoints {
 const val SITE = "https://seyro.link"
 const val SUBSCRIPTIONS = "https://sub.seyro.link"
}
class MainActivity : ComponentActivity() {
 private var mapVisible by mutableStateOf(false)
 override fun onResume() {
  super.onResume()
  mapVisible = true
 }
 override fun onPause() {
  mapVisible = false
  super.onPause()
 }
 private var vpnMessage by mutableStateOf("")
 private var permissionPending by mutableStateOf(false)
 private val vpnPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
  permissionPending = false
  if (result.resultCode == android.app.Activity.RESULT_OK) startSelectedVpn()
  else vpnMessage = "Разрешение VPN не предоставлено"
 }
 private fun startSelectedVpn(switching: Boolean = false, requestedLink: String? = null) {
  try {
   val store = ServerStore(this)
   val link = requireNotNull(requestedLink ?: store.selected())
   val prefs = getSharedPreferences("vpn_settings", MODE_PRIVATE)
   val mtu = prefs.getString("mtu", "Авто")?.toIntOrNull()?.takeIf { it in listOf(1280, 1400, 1500) } ?: 1500
   val dns = prefs.getString("dns", "Авто")?.takeIf { it in listOf("1.1.1.1", "8.8.8.8") } ?: "1.1.1.1"
   val excluded = ArrayList(prefs.getStringSet("excluded_apps", emptySet()).orEmpty())
   val candidate = TransportSelector.choose(link, store.servers(), prefs.getString("protocol", "Авто") ?: "Авто", mtu,
    prefs.getBoolean("bypass_ru", true), prefs.getBoolean("bypass_lan", true))
   if (candidate == null) { Diagnostics.record(this, Diagnostics.Event.NO_PROFILE); vpnMessage = "Нет подходящего профиля для выбранного транспорта"; return }
   Diagnostics.record(this, if (candidate.transport == "xhttp") Diagnostics.Event.XHTTP else Diagnostics.Event.TCP)
   val config = candidate.config
   val fallback = TransportSelector.fallback(candidate, store.servers(),
    prefs.getString("protocol", "Авто") ?: "Авто", mtu,
    prefs.getBoolean("bypass_ru", true), prefs.getBoolean("bypass_lan", true))
   check(android.net.VpnService.prepare(this) == null)
   startForegroundService(Intent(this, SeyroVpnService::class.java)
    .setAction(if (switching) SeyroVpnService.SWITCH else SeyroVpnService.START).putExtra(SeyroVpnService.CONFIG, config)
    .putExtra(SeyroVpnService.FALLBACK, fallback?.config)
    .putExtra("previous_link", store.selected())
    .putExtra(SeyroVpnService.RECONNECT, prefs.getBoolean("reconnect", true))
    .putExtra(SeyroVpnService.BYPASS_RU, prefs.getBoolean("bypass_ru", true))
    .putExtra(SeyroVpnService.BYPASS_LAN, prefs.getBoolean("bypass_lan", true))
    .putExtra(SeyroVpnService.MTU, mtu).putExtra(SeyroVpnService.DNS, dns)
    .putStringArrayListExtra(SeyroVpnService.EXCLUDED, excluded))
   store.select(candidate.link)
   vpnMessage = ""
  } catch (failure: Exception) {
   vpnMessage = "Не удалось запустить VPN: проверьте профиль сервера и разрешение"
  }
 }
 private fun requestVpn() {
  if (permissionPending) return
  try {
   val request = android.net.VpnService.prepare(this)
   if (request == null) startSelectedVpn()
   else { permissionPending = true; vpnPermission.launch(request) }
  } catch (failure: Exception) {
   permissionPending = false
   vpnMessage = "Не удалось запросить разрешение VPN"
  }
 }
 private val vpnSnapshots by lazy { VpnSnapshotClient(this) }
 private var status by mutableStateOf("Проверка не выполнена")
 private var busy by mutableStateOf(false)
 private var progress by mutableStateOf<Float?>(null)
 private var downloading by mutableStateOf(false)
 private var release by mutableStateOf<ReleaseInfo?>(null)
 private var apk by mutableStateOf<File?>(null)
 @Suppress("DEPRECATION")
 private fun checkUpdate(restorePending: Boolean = false) {
  if (busy) return
  // Restore an in-flight or downloaded update before starting another release check.
  val pending = UpdateDownloadService.state.value
  if (pending?.running == true) return
  if (restorePending && pending?.file?.isFile == true) return
  busy = true
  status = "Проверка обновлений..."
  release = null
  apk = null
  Thread {
   val result = runCatching {
    val info = packageManager.getPackageInfo(packageName, 0)
    ReleaseChecker.check(if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong())
   }
   runOnUiThread {
    busy = false
    result.onSuccess { release = it; apk = null; status = if (it == null) "Установлена актуальная версия" else "" }
    result.onFailure { status = "Не удалось проверить обновления: " + (it.message ?: "неизвестная ошибка") }
   }
  }.start()
 }
 private val notificationPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
 private fun download() {
  val item = release ?: return
  if (busy) return
  if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
   notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
  }
  busy = true
  downloading = true
  status = "Загрузка..."
  try {
   val metadata = org.json.JSONObject().put("versionCode", item.versionCode)
    .put("versionName", item.versionName).put("apkUrl", item.apkUrl).put("sha256", item.sha256)
   androidx.core.content.ContextCompat.startForegroundService(this,
    android.content.Intent(this, UpdateDownloadService::class.java).putExtra("metadata", metadata.toString()))
  } catch (e: Exception) {
   busy = false
   downloading = false
   status = "Ошибка обновления: " + e.message
  }
 }
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  actionBar?.hide()
  Diagnostics.record(this, Diagnostics.Event.APP_START)
  val installedInfo = packageManager.getPackageInfo(packageName, 0)
  @Suppress("DEPRECATION")
  val installedCode = if (Build.VERSION.SDK_INT >= 28) installedInfo.longVersionCode else installedInfo.versionCode.toLong()
  val installedVersion = installedInfo.versionName ?: "—"
  setContent {
   LaunchedEffect(Unit) {
    UpdateDownloadService.state.collect { result ->
     if (result != null) {
      release = result.release
      busy = result.running
      downloading = result.running
      progress = if (result.running && result.total > 0) (result.bytes.toFloat() / result.total).coerceIn(0f, 1f) else null
      apk = result.file?.takeIf { it.isFile }
      status = when {
       result.running -> "Загружено: ${result.bytes / 1024} КБ"
       apk != null -> "Обновление готово к установке"
       result.file != null -> "APK отсутствует. Скачайте обновление повторно."
       else -> "Ошибка обновления: " + result.error
      }
     }
    }
   }
   val prefs = remember { getSharedPreferences("vpn_settings", MODE_PRIVATE) }
   DisposableEffect(vpnSnapshots) {
    vpnSnapshots.start(allowProcessCreation = false)
    onDispose { vpnSnapshots.stop() }
   }
   val snapshot by vpnSnapshots.snapshots.collectAsState()
   val vpnState = snapshot?.phase ?: "Не подключено"
   val speed = snapshot?.speed
   fun speedText(value: Double?) = if (vpnState == "Подключено" && value != null) String.format(java.util.Locale.getDefault(), "%.2f Мбит/с", value) else "— Мбит/с"
   val latencyMs = snapshot?.latencyMs
   val connectedSince = snapshot?.connectedSince ?: 0L
   var elapsed by remember { mutableStateOf(0L) }
   LaunchedEffect(connectedSince) {
    elapsed = 0L
    while (connectedSince > 0L) {
     elapsed = ((android.os.SystemClock.elapsedRealtime() - connectedSince) / 1000L).coerceAtLeast(0L)
     kotlinx.coroutines.delay(1000)
    }
   }
   val active = vpnState in listOf("Переключение сервера…", "Подключение…", "Ядро запущено", "Подключено", "VPN: нет ответа")
   val store = remember { ServerStore(this@MainActivity) }
   val subscriptionPrefs = remember { getSharedPreferences("subscription", MODE_PRIVATE) }
   var servers by remember { mutableStateOf(store.servers()) }
   var selected by remember { mutableStateOf(store.selected()) }
   var serverChecks by remember { mutableStateOf<Map<String, Long?>>(emptyMap()) }
   var checkingServers by remember { mutableStateOf(false) }
   DisposableEffect(subscriptionPrefs) {
    val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
     servers = store.servers()
     selected = store.selected()
    }
    subscriptionPrefs.registerOnSharedPreferenceChangeListener(listener)
    onDispose { subscriptionPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
   }
   var theme by remember { mutableStateOf(prefs.getString("theme", "Системная") ?: "Системная") }
   val dark = theme == "Тёмная" || (theme == "Системная" && androidx.compose.foundation.isSystemInDarkTheme())
   SideEffect {
    window.statusBarColor = if (dark) 0xFF050F1B.toInt() else 0xFFF2F7FC.toInt()
    window.navigationBarColor = if (dark) 0xFF0C2030.toInt() else 0xFFFFFFFF.toInt()
    androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
     isAppearanceLightStatusBars = !dark
     isAppearanceLightNavigationBars = !dark
    }
   }
   MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFF45D9FF), onPrimary = Color(0xFF002A40), background = Color(0xFF050F1B), surface = Color(0xFF0C2030), surfaceVariant = Color(0xFF142D40), onSurface = Color(0xFFE7F3FF), onSurfaceVariant = Color(0xFFA7BED0), secondaryContainer = Color(0xFF123D59)) else lightColorScheme(primary = Color(0xFF0067B8), onPrimary = Color.White, background = Color(0xFFF2F7FC), surface = Color.White, surfaceVariant = Color(0xFFE0EDF8), onSurface = Color(0xFF142D45), onSurfaceVariant = Color(0xFF48647E), secondaryContainer = Color(0xFFD4E9FC))) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val accountSession = remember { com.seyro.vpn.account.AccountSession() }
    val observedTariffs = accountSession.tariffFlow.collectAsState()
    val accountState by accountSession.stateFlow.collectAsState()
    androidx.activity.compose.BackHandler(enabled = page != 0) { page = if (page == 7 || page in 8..9) 6 else if (page in 4..5) 3 else 0 }
    Scaffold(bottomBar = {
     NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
      listOf("Главная", "Серверы", "Подписка", "Настройки").forEachIndexed { i, name ->
       NavigationBarItem(selected = page == i || (page in 4..5 && i == 3), onClick = { page = i }, icon = { SeyroIcon(listOf(SeyroGlyph.HOME, SeyroGlyph.SERVERS, SeyroGlyph.SUBSCRIPTION, SeyroGlyph.SETTINGS)[i]) }, label = { PowerButtonLabel(name) })
      }
     }
    }) { padding ->
     key(page) {
     val screen = page
     Box(Modifier.fillMaxSize().padding(padding)) {
     Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp).then(if (screen == 4) Modifier else Modifier.verticalScroll(rememberScrollState())), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      when(screen) {
       7 -> {
           var retry by remember { mutableStateOf(0) }
           var loading by remember { mutableStateOf(true) }
           var error by remember { mutableStateOf<String?>(null) }
           LaunchedEffect(retry) {
               loading = true
               error = null
               val request = accountSession.beginCatalog()
               try {
                   val items = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                       com.seyro.vpn.account.PlanCatalog().load()
                   }
                   accountSession.completeCatalog(request, items)
               } catch (e: kotlinx.coroutines.CancellationException) {
                   throw e
               } catch (e: Exception) {
                   error = "Не удалось загрузить тарифы. Проверьте соединение."
               } finally {
                   loading = false
               }
           }
           com.seyro.vpn.account.TariffScreen(observedTariffs.value, onSelect = {}, onBack = { page = 6 },
               loading = loading, error = error, onRetry = { retry++ })
       }
       8, 9 -> {
        com.seyro.vpn.auth.AuthForm(registration = screen == 9, onBack = { page = 6 },
         onSwitch = { page = if (screen == 9) 8 else 9 }, onSubmit = { _, _ -> })
       }
       6 -> {
        OutlinedButton(onClick = { page = 8 }, modifier = Modifier.fillMaxWidth()) { Text("Вход по электронной почте") }
        com.seyro.vpn.account.AccountScreen(accountState, onTelegram = { val request = accountSession.begin(); accountSession.fail(request) }, onTariffs = { page = 7 }, onLogout = { accountSession.logout() }, onRetry = { accountSession.logout() })
       }
       0 -> {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
         Text("SEYRO VPN", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
         FilledTonalIconButton(onClick = { page = 6 }, modifier = Modifier.size(48.dp)) {
          val tint = MaterialTheme.colorScheme.primary
          Canvas(Modifier.size(28.dp).semantics { contentDescription = "Аккаунт" }) {
           val stroke = Stroke(2.dp.toPx())
           drawCircle(tint, radius = size.width * 0.46f, style = stroke)
           drawCircle(tint, radius = size.width * 0.13f, center = Offset(center.x, size.height * 0.34f), style = stroke)
           drawArc(tint, 180f, 180f, false, Offset(size.width * 0.24f, size.height * 0.53f), androidx.compose.ui.geometry.Size(size.width * 0.52f, size.height * 0.43f), style = stroke)
          }
         }
        }
        val targetColor = when (vpnState) {
         "Подключено" -> androidx.compose.ui.graphics.Color(0xFF20D990)
         "Подключение…", "Отключение…" -> MaterialTheme.colorScheme.primary
         "Ошибка запуска VPN", "VPN: нет ответа" -> MaterialTheme.colorScheme.error
         else -> MaterialTheme.colorScheme.primary
        }
        val indicator by animateColorAsState(targetColor, tween(260), label = "vpn color")
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium), label = "vpn press")
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
         Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(vpnState, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
          val moving = vpnState in listOf("Подключение…", "Отключение…", "Переключение сервера…")
          val pulse = if (mapVisible && moving) {
           val transition = rememberInfiniteTransition(label = "connection")
           val phase by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
           phase
          } else if (mapVisible && vpnState == "Подключено") {
           val transition = rememberInfiniteTransition(label = "connected glow")
           val phase by transition.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "soft glow")
           phase
          } else 0.65f
          androidx.compose.animation.AnimatedVisibility(vpnState == "Подключение…" || vpnState == "Отключение…") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
          val mapColor = MaterialTheme.colorScheme.primary
          val animated = mapVisible && (moving || vpnState == "Подключено")
          val sweep = if (animated) {
           val transition = rememberInfiniteTransition(label = "map and ring motion")
           val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(6500, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart), label = "travel")
           phase
          } else 0f
          val connected = vpnState == "Подключено"
          val sparkCount = if (connected) 12 else 4
          val sparkColor = if (connected) Color(0xFF20D990) else mapColor
          val sparkCandidates = remember { worldDots.filter { kotlin.math.abs(it.x - 0.5f) > 0.25f } }
          var sparkPool by remember { mutableStateOf(sparkCandidates.shuffled().take(12)) }
          val sparkTransition = if (mapVisible) {
           val transition = rememberInfiniteTransition(label = "map sparks")
           transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "spark glow")
          } else null
          val sparkPhase = sparkTransition?.value ?: 0f
          LaunchedEffect(sparkTransition, connected) {
           if (sparkTransition != null) {
            sparkPool = sparkCandidates.shuffled().take(12)
            var previous = sparkTransition.value
            snapshotFlow { sparkTransition.value }.collect { phase ->
             if (phase < previous) sparkPool = sparkCandidates.shuffled().take(12)
             previous = phase
            }
           }
          }
          Box(Modifier.fillMaxWidth().height(190.dp), contentAlignment = Alignment.Center) {
           Canvas(Modifier.fillMaxSize()) {
            val mapHeight = minOf(size.height, size.width * 0.52f * 1.08f)
            val mapWidth = size.width * 1.08f
            val left = (size.width - mapWidth) / 2f
            val top = (size.height - mapHeight) / 2f
            for (dot in worldDots) {
             val wave = if (animated) ((kotlin.math.cos((dot.x - sweep) * 2.0 * Math.PI) + 1.0) / 2.0).toFloat() else 0f
             drawCircle(mapColor.copy(alpha = 0.18f + 0.30f * wave), radius = (0.85f + 0.25f * wave).dp.toPx(), center = Offset(left + dot.x * mapWidth, top + dot.y * mapHeight))
            }
            repeat(minOf(sparkCount, sparkPool.size)) { index ->
             val dot = sparkPool[index]
             val phase = ((sparkPhase - index.toFloat() / sparkCount * 0.35f) / 0.65f).coerceIn(0f, 1f)
             val glow = kotlin.math.sin(phase * Math.PI).toFloat().coerceIn(0f, 1f)
             if (glow > 0f) {
              val point = Offset(left + dot.x * mapWidth, top + dot.y * mapHeight)
              val halo = 5.4.dp.toPx()
              drawCircle(Brush.radialGradient(listOf(sparkColor.copy(alpha = glow * 0.65f), Color.Transparent), point, halo), halo, point)
              drawCircle(sparkColor.copy(alpha = glow), 1.8.dp.toPx(), point)
             }
            }
            val radius = size.minDimension * 0.43f
            drawCircle(Brush.radialGradient(listOf(indicator.copy(alpha = 0.48f * pulse), Color.Transparent), center, radius * 1.15f), radius * 1.15f)
            for (i in 0 until 60) {
             val angle = i * Math.PI / 30
             val x = kotlin.math.cos(angle).toFloat()
             val y = kotlin.math.sin(angle).toFloat()
             drawLine(indicator.copy(alpha = if (i % 5 == 0) 0.55f else 0.20f), Offset(center.x + x * radius, center.y + y * radius), Offset(center.x + x * (radius + 5.dp.toPx()), center.y + y * (radius + 5.dp.toPx())), 1.dp.toPx())
            }
            drawCircle(indicator.copy(alpha = 0.40f * pulse), radius * 0.90f, style = Stroke(12.dp.toPx()))
            drawCircle(Brush.sweepGradient(listOf(indicator, indicator.copy(alpha = 0.25f), indicator), center), radius * 0.90f, style = Stroke(4.dp.toPx()))
            if (animated) drawArc(indicator.copy(alpha = 0.95f), startAngle = sweep * 360f, sweepAngle = 48f, useCenter = false, topLeft = Offset(center.x - radius, center.y - radius), size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f), style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
           }
          Button(onClick = {
           if (active) {
            runCatching { startService(Intent(this@MainActivity, SeyroVpnService::class.java).setAction(SeyroVpnService.STOP)) }
             .onFailure { vpnMessage = "Не удалось остановить VPN" }
           } else if (selected == null) { page = if (servers.isEmpty()) 2 else 1 } else requestVpn()
          }, enabled = !permissionPending && vpnState != "Отключение…" ,
           interactionSource = interaction,
           modifier = Modifier.size(136.dp).graphicsLayer { val breathing = if (animated) 1f + 0.025f * pulse else 1f; scaleX = scale * breathing; scaleY = scale * breathing }, shape = androidx.compose.foundation.shape.CircleShape,
           contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
           colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = indicator)) {
           Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SeyroIcon(SeyroGlyph.POWER, Modifier.size(if (active && connectedSince > 0L) 30.dp else 38.dp))
            PowerButtonLabel(if (active) "Отключить" else if (selected == null) "Настроить" else "Подключить")
            if (active && connectedSince > 0L) PowerButtonLabel(String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", elapsed / 3600, elapsed / 60 % 60, elapsed % 60))
           }
          }
          }
          if (vpnMessage.isNotEmpty()) Text(vpnMessage, color = MaterialTheme.colorScheme.error)
          if (selected == null) Text(if (servers.isEmpty()) "Добавьте подписку для подключения" else "Выберите сервер для подключения", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
          if (vpnState == "Ядро запущено") Text("Проверяем доступность HTTPS")
          if (vpnState == "VPN: нет ответа") Text("Нет доступа через VPN", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
         }
        }
        OutlinedCard(onClick = { page = if (servers.isEmpty()) 2 else 1 }, modifier = Modifier.fillMaxWidth()) {
         Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Выбранный сервер", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          Text(selected?.let { ServerStore.label(it) } ?: if (servers.isEmpty()) "Нет серверов" else "Не выбран", modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge)
          var physicalNetwork by remember { mutableStateOf("—") }
          LaunchedEffect(mapVisible) {
           if (mapVisible) {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            while (true) {
             physicalNetwork = runCatching {
              val active = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
              val physical = if (active != null && active.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) listOf(active)
               else cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }.filter {
                it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
               }
              val types = physical.map {
               when {
                it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "Сотовая связь"
                it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Другая сеть"
               }
              }.distinct()
              when {
               types.isEmpty() -> "Нет сети"
               physical.none { it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) } -> "Без интернета"
               types.size == 1 -> types.single()
               else -> "Несколько сетей"
              }
             }.getOrDefault("Нет данных")
             kotlinx.coroutines.delay(2000)
            }
           }
          }
          HorizontalDivider()
          var responseInfo by remember { mutableStateOf(false) }
          Column {
           Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Отклик через VPN", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text("Текущая сеть", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
           }
           Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
             Text(if (vpnState == "Подключено") latencyMs?.let { "$it мс" } ?: "—" else "—", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
             IconButton(onClick = { responseInfo = true }, modifier = Modifier.semantics { contentDescription = "Информация об отклике VPN" }) { Text("ⓘ", style = MaterialTheme.typography.titleMedium) }
            }
            Column(Modifier.weight(1f)) {
             Text(physicalNetwork, style = MaterialTheme.typography.titleMedium)
            }
           }
          }
          if (responseInfo) androidx.compose.ui.window.Dialog(onDismissRequest = { responseInfo = false }) {
           OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
           ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
             Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("ⓘ", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall)
              Text("Отклик через VPN", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
             }
             HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
             Text("Время получения HTTPS-ответа от внешнего ресурса через VPN с учётом DNS и установки соединения. Чем меньше значение, тем быстрее отклик соединения.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
             Button(onClick = { responseInfo = false }, modifier = Modifier.fillMaxWidth()) { Text("Понятно") }
            }
           }
          }
         }
        }
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
         Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
           Column(Modifier.weight(1f)) { Text("↓ Загрузка", style = MaterialTheme.typography.labelMedium); Text(speedText(speed?.down), style = MaterialTheme.typography.titleMedium) }
           Column(Modifier.weight(1f)) { Text("↑ Отдача", style = MaterialTheme.typography.labelMedium); Text(speedText(speed?.up), style = MaterialTheme.typography.titleMedium) }
          }
         }
        }
       }
       1 -> {
        fun refreshServers() {
         if (checkingServers || servers.isEmpty()) return
          checkingServers = true
          val serverSnapshot = servers.toList()
          serverChecks = emptyMap()
          Thread {
           val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
           try {
            val results = serverSnapshot.map { link -> link to pool.submit<Long?> {
             runCatching {
              val endpoint = if (link.trimStart().startsWith("{")) {
               val outs = org.json.JSONObject(link).getJSONArray("outbounds")
               val out = (0 until outs.length()).map { outs.getJSONObject(it) }.first { it.optString("protocol") == "vless" }
               val node = out.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0)
               node.getString("address") to node.getInt("port")
              } else {
               val uri = java.net.URI(link)
               requireNotNull(uri.host) to uri.port
              }
              val address = java.net.InetSocketAddress(endpoint.first, endpoint.second)
              val start = android.os.SystemClock.elapsedRealtime()
              java.net.Socket().use { socket -> socket.connect(address, 3000) }
              (android.os.SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
             }.getOrNull()
            } }
            for ((link, result) in results) {
             val value = runCatching { result.get() }.getOrNull()
             runOnUiThread { serverChecks = serverChecks + (link to value) }
            }
           } finally {
            pool.shutdownNow()
            runOnUiThread { checkingServers = false }
           }
          }.start()
        }
        LaunchedEffect(servers.toList()) { refreshServers() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
         Text("Серверы", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
         IconButton(enabled = !checkingServers && servers.isNotEmpty(), onClick = { refreshServers() }) {
          if (checkingServers) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
          else Text("↻", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
         }
        }
        OutlinedCard(
         modifier = Modifier.fillMaxWidth(),
         shape = RoundedCornerShape(12.dp),
         colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
         Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          if (servers.isEmpty()) Text("Нет загруженных серверов")
          servers.forEach { link ->
           Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected == link, enabled = !permissionPending && (!active && vpnState != "Отключение…" || vpnState in listOf("Подключено", "VPN: нет ответа")), onClick = {
             if (selected != link) {
              if (active) startSelectedVpn(switching = true, requestedLink = link) else store.select(link)
             }
            })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
             Text(ServerStore.label(link))
             val delay = serverChecks[link]
             val checked = serverChecks.containsKey(link)
             Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(if (!checked) { if (checkingServers) "Проверка…" else "Не проверен" } else if (delay != null) "● Доступен" else "● Недоступен", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = if (!checked) MaterialTheme.colorScheme.onSurfaceVariant else if (delay != null) Color(0xFF20B980) else MaterialTheme.colorScheme.error)
              Text(delay?.let { "$it мс" } ?: "—", style = MaterialTheme.typography.labelMedium)
             }
            }
           }
          }
         }
        }
       }
       2 -> SubscriptionScreen(this@MainActivity)
       5 -> {
        TextButton(onClick = { page = 3 }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { Text("Назад к настройкам", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
        DiagnosticsScreen(this@MainActivity, vpnPhase = vpnState)
       }
       4 -> {
        TextButton(onClick = { page = 3 }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { Text("Назад к настройкам", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) }
        AppRouting(this@MainActivity, Modifier.weight(1f))
       }
       3 -> {
        Text("Настройки", style = MaterialTheme.typography.titleLarge)
        VpnSettings(this@MainActivity, routingStatus = snapshot?.routingStatus.orEmpty(), onRoutingChanged = {
         if (active) {
          val prefs = getSharedPreferences("vpn_settings", MODE_PRIVATE)
          runCatching { startService(Intent(this@MainActivity, SeyroVpnService::class.java).setAction(SeyroVpnService.ROUTING)
           .putExtra(SeyroVpnService.BYPASS_RU, prefs.getBoolean("bypass_ru", true))
           .putExtra(SeyroVpnService.BYPASS_LAN, prefs.getBoolean("bypass_lan", true))) }
         }
        }, onAppRouting = { page = 4 }, onTransportChanged = { if (vpnState in listOf("Подключено", "VPN: нет ответа")) startSelectedVpn(switching = true) })
        SettingsCategory("Оформление") {
        listOf("Системная", "Светлая", "Тёмная").forEach { option ->
         Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
          RadioButton(selected = theme == option, onClick = { theme = option; prefs.edit().putString("theme", option).apply() })
          Text(option)
         }
        }
        }
        SettingsCategory("Диагностика") { TextButton(onClick = { page = 5 }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { Text("Журнал диагностики", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) } }
        SettingsCategory("Обновления приложения") {
        var historyOpen by remember { mutableStateOf(false) }
        TextButton(onClick = { historyOpen = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
         Text("История версий", Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        if (historyOpen) {
         val history = remember {
          runCatching { assets.open("version-history.txt").bufferedReader().use { it.readText() } }
           .getOrElse { "История этой сборки недоступна. Список изменений: GitHub Releases." }
         }
         AlertDialog(
          onDismissRequest = { historyOpen = false },
          title = {
           Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("История версий", modifier = Modifier.weight(1f), softWrap = true)
            IconButton(onClick = { historyOpen = false }, modifier = Modifier.semantics { contentDescription = "Закрыть" }) {
             val closeColor = MaterialTheme.colorScheme.primary
             Canvas(Modifier.size(20.dp)) {
              val stroke = 2.dp.toPx()
              drawLine(closeColor, Offset(0f, 0f), Offset(size.width, size.height), stroke)
              drawLine(closeColor, Offset(size.width, 0f), Offset(0f, size.height), stroke)
             }
            }
           }
          },
          containerColor = MaterialTheme.colorScheme.surface,
          shape = RoundedCornerShape(24.dp),
          properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
          modifier = Modifier.fillMaxWidth(0.94f).widthIn(max = 640.dp).fillMaxHeight(0.82f),
          text = {
           Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            history.split("\n\n").filter { it.isNotBlank() }.forEach { section ->
             Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
              Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
               val lines = section.lines().filter { it.isNotBlank() }
               Text(lines.first(), modifier = Modifier.fillMaxWidth(), softWrap = true, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
               lines.drop(1).forEach { line ->
                Text(line, modifier = Modifier.fillMaxWidth(), softWrap = true, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
               }
              }
             }
            }
           }
          },
          confirmButton = {}
         )
        }
        Text("Текущая версия: $installedVersion")
        release?.let { Text("Доступная версия: ${it.versionName}") }
        if (!downloading && status.isNotBlank()) Text(status)
        if (downloading) {
         UpdateDownloadProgress(progress)
        } else if (apk == null) Button(
         onClick = { if (release != null) download() else checkUpdate() },
         enabled = !busy,
         modifier = Modifier.fillMaxWidth(),
         contentPadding = PaddingValues(12.dp)
        ) {
         Text(when {
          busy -> "Проверка обновлений…"
          release != null -> "Скачать APK"
          else -> "Проверить обновления"
         }, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, softWrap = true)
        }
        if (!downloading && apk != null) Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), onClick = {
         val file = apk; val item = release
         if (file != null && item != null && !busy) {
          busy = true
          status = "Проверка APK перед установкой..."
          Thread {
           val verified = runCatching { ApkVerifier.verify(applicationContext, file, item) }
           runOnUiThread {
            busy = false
            verified.onSuccess {
             runCatching { ApkInstaller.requestVerified(this@MainActivity, file) }
              .onSuccess { status = "Подтвердите установку или разрешите установку из этого источника и повторите." }
              .onFailure { status = "Ошибка установки: " + (it.message ?: it.javaClass.simpleName) }
            }.onFailure { apk = null; status = "Ошибка проверки: " + (it.message ?: it.javaClass.simpleName) }
           }
          }.start()
         }
        }) { Text(if (busy) "Проверка APK…" else "Установить обновление", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, softWrap = true) }
        }
       }
      }
     }
     }
     }
    }
   }
  }
  checkUpdate(restorePending = true)
 }
}

@Composable
internal fun UpdateDownloadProgress(fraction: Float?) {
 val animatedProgress by animateFloatAsState(targetValue = fraction ?: 0f, animationSpec = tween(300), label = "updateProgress")
 val shape = RoundedCornerShape(50)
 val fill = MaterialTheme.colorScheme.primary
 val track = MaterialTheme.colorScheme.surfaceVariant
 Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(track)
  .semantics {
   progressBarRangeInfo = if (fraction == null) ProgressBarRangeInfo.Indeterminate
    else ProgressBarRangeInfo(fraction, 0f..1f)
  }, contentAlignment = Alignment.Center) {
  if (fraction == null) {
   LinearProgressIndicator(modifier = Modifier.matchParentSize(), color = fill.copy(alpha = 0.30f), trackColor = track)
  } else {
   Box(Modifier.matchParentSize()) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(animatedProgress.coerceIn(0f, 1f)).background(fill.copy(alpha = 0.35f)))
   }
  }
  Text(if (fraction == null) "Загрузка APK…" else "Загрузка APK — ${(fraction * 100).toInt()}%",
   modifier = Modifier.fillMaxWidth().padding(12.dp), textAlign = TextAlign.Center,
   color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge)
 }
}
