package com.seyro.vpn

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SettingsCategory(title: String, content: @Composable ColumnScope.() -> Unit) {
 OutlinedCard(Modifier.fillMaxWidth()) {
  Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
   val glyph = when(title) {
    "Подключение" -> SeyroGlyph.POWER
    "Сеть" -> SeyroGlyph.NETWORK
    "Маршрутизация" -> SeyroGlyph.ROUTING
    "Оформление" -> SeyroGlyph.PALETTE
    "Ядро Xray" -> SeyroGlyph.CORE
    "Обновления приложения" -> SeyroGlyph.UPDATE
    else -> SeyroGlyph.SETTINGS
   }
   Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    SeyroIcon(glyph, tint = MaterialTheme.colorScheme.primary)
    Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
   }
   content()
  }
 }
}

@Composable
fun VpnSettings(context: Context, onAppRouting: () -> Unit, onTransportChanged: () -> Unit = {}, routingStatus: String = "", onRoutingChanged: () -> Unit = {}) {
 val prefs = remember { context.getSharedPreferences("vpn_settings", Context.MODE_PRIVATE) }
 SettingsCategory("Подключение") {
  SettingChoice(prefs, "protocol", "Транспорт", listOf("Авто", "Reality TCP", "Reality XHTTP"), onChanged = onTransportChanged)
  SettingSwitch(prefs, "reconnect", "Автопереподключение", true)
 }
 SettingsCategory("Сеть") {
  SettingChoice(prefs, "mtu", "MTU", listOf("Авто", "1280", "1400", "1500"))
  SettingChoice(prefs, "dns", "DNS", listOf("Авто", "1.1.1.1", "8.8.8.8"))
 }
 SettingsCategory("Маршрутизация") {
  SettingSwitch(prefs, "bypass_ru", "Российские домены и IP напрямую", true, onRoutingChanged)
  SettingSwitch(prefs, "bypass_lan", "Локальная сеть напрямую", true, onRoutingChanged)
  if (routingStatus.isNotBlank()) Text(routingStatus, style = MaterialTheme.typography.bodySmall)
  TextButton(onClick = onAppRouting, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { Text("Исключения приложений", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
 }
 Text("Правила обхода применяются к новым соединениям. Для изменения MTU, DNS и исключений приложений переподключите VPN.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SettingChoice(prefs: android.content.SharedPreferences, key: String, label: String, options: List<String>, onChanged: () -> Unit = {}) {
 var value by remember { mutableStateOf(prefs.getString(key, options.first()) ?: options.first()) }
 var expanded by remember { mutableStateOf(false) }
 Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
  Text(label)
  var anchorWidth by remember { mutableIntStateOf(0) }
  val density = LocalDensity.current
  val colors = MaterialTheme.colorScheme
  Box(Modifier.fillMaxWidth().onSizeChanged { anchorWidth = it.width }) {
   OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
    Text(value, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Text(if (expanded) "▴" else "▾", color = colors.primary)
   }
   DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
    modifier = if (anchorWidth > 0) Modifier.width(with(density) { anchorWidth.toDp() }) else Modifier,
    shape = RoundedCornerShape(16.dp), containerColor = colors.surface,
    tonalElevation = 0.dp, border = BorderStroke(1.dp, colors.outlineVariant)) {
    options.forEach { option ->
     DropdownMenuItem(text = { Text(option, color = if (option == value) colors.primary else colors.onSurface,
      fontWeight = if (option == value) FontWeight.SemiBold else FontWeight.Normal) },
      trailingIcon = { if (option == value) Text("✓", color = colors.primary) }, onClick = {
      expanded = false
      if (value != option) {
       value = option
       prefs.edit().putString(key, option).apply()
       onChanged()
      }
     })
    }
   }
  }
 }
}

@Composable
private fun SettingSwitch(prefs: android.content.SharedPreferences, key: String, label: String, default: Boolean, onChanged: () -> Unit = {}) {
 var value by remember { mutableStateOf(prefs.getBoolean(key, default)) }
 Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
  Text(label, modifier = Modifier.weight(1f))
  Switch(checked = value, onCheckedChange = {
   value = it
   prefs.edit().putBoolean(key, it).apply()
   onChanged()
  })
 }
}
