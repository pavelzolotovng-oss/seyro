package com.seyro.vpn

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow

object Diagnostics {
    enum class Event(val label: String) {
        APP_START("Приложение запущено"), SUB_START("Запрос подписки"),
        SUB_OK("Подписка получена"), SUB_FAIL("Ошибка подписки"),
        HWID_OK("HWID получен"), HTTP("Ответ HTTP"),
        VPN_START("Запуск VPN"), GEO_OK("GeoIP / GeoSite проверены"),
        TUN_START("Запуск TUN / Xray"), VPN_OK("Ядро запущено; трафик не проверен"),
        RECONNECT("Повторное подключение"), FALLBACK("Попытка резервного транспорта"), TRAFFIC_OK("HTTPS через VPN доступен"), TRAFFIC_FAIL("Проверка HTTPS через VPN не пройдена"), VPN_FAIL("Ошибка запуска VPN"), VPN_STOP("VPN остановлен"),
        TCP("Выбран Reality TCP"), XHTTP("Выбран Reality XHTTP"),
        NO_PROFILE("Нет подходящего профиля"), UPDATE_FAIL("Ошибка обновления APK")
    }
    val entries = MutableStateFlow<List<String>>(emptyList())
    @Synchronized fun load(context: Context) {
        entries.value = context.getSharedPreferences("diagnostics", 0)
            .getString("events", "").orEmpty().lineSequence().filter { it.isNotBlank() }.takeLastSafe()
    }
    private fun Sequence<String>.takeLastSafe() = toList().takeLast(200)
    @Synchronized fun record(context: Context, event: Event, number: Int? = null) {
        detail(context, event.label + (number?.let { " ($it)" } ?: ""))
    }
    @Synchronized internal fun detail(context: Context, message: String) {
        val time = java.text.SimpleDateFormat("dd.MM HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        val line = "$time | $message"
        val prefs = context.getSharedPreferences("diagnostics", 0)
        val next = (prefs.getString("events", "").orEmpty().lines().filter { it.isNotBlank() } + line).takeLast(200)
        prefs.edit().putString("events", next.joinToString("\n")).apply()
        entries.value = next
    }
    @Synchronized fun clear(context: Context) {
        context.getSharedPreferences("diagnostics", 0).edit().remove("events").apply()
        entries.value = emptyList()
    }
}

@Composable
fun DiagnosticsScreen(context: Context) {
    val entries by Diagnostics.entries.collectAsState()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Diagnostics.load(context) }
    Text("Журнал диагностики", style = MaterialTheme.typography.titleLarge)
    Text("Последние 200 событий. Хранится только на устройстве.")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), enabled = entries.isNotEmpty(), onClick = {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("SEYRO diagnostics", entries.joinToString("\n")))
            copied = true
        }) { Text("Копировать", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        OutlinedButton(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), enabled = entries.isNotEmpty(), onClick = { Diagnostics.clear(context); copied = false }) { Text("Очистить", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
    }
    if (copied) Text("Журнал скопирован")
    if (entries.isEmpty()) Text("Нет событий")
    entries.asReversed().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}
