package com.seyro.vpn

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun VpnSettings(context: Context) {
 val prefs = remember { context.getSharedPreferences("vpn_settings", Context.MODE_PRIVATE) }
 Text("Подключение", style = MaterialTheme.typography.titleLarge)
 SettingChoice(prefs, "protocol", "Транспорт", listOf("Авто", "Reality TCP", "Reality XHTTP"))
 SettingChoice(prefs, "mtu", "MTU", listOf("Авто", "1280", "1400", "1500"))
 SettingChoice(prefs, "dns", "DNS", listOf("Авто", "1.1.1.1", "8.8.8.8"))
 SettingSwitch(prefs, "reconnect", "Автопереподключение", true)
 HorizontalDivider()
 Text("Маршрутизация", style = MaterialTheme.typography.titleLarge)
 SettingSwitch(prefs, "bypass_ru", "Российские домены и IP напрямую", true)
 SettingSwitch(prefs, "bypass_lan", "Локальная сеть напрямую", true)
 Text("Настройки сохраняются. Применение к трафику станет доступно после интеграции VPN-ядра.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SettingChoice(prefs: android.content.SharedPreferences, key: String, label: String, options: List<String>) {
 var value by remember { mutableStateOf(prefs.getString(key, options.first()) ?: options.first()) }
 var expanded by remember { mutableStateOf(false) }
 Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
  Text(label, modifier = Modifier.weight(1f))
  Box {
   OutlinedButton(onClick = { expanded = true }) { Text(value) }
   DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
    options.forEach { option ->
     DropdownMenuItem(text = { Text(option) }, onClick = {
      value = option
      prefs.edit().putString(key, option).apply()
      expanded = false
     })
    }
   }
  }
 }
}

@Composable
private fun SettingSwitch(prefs: android.content.SharedPreferences, key: String, label: String, default: Boolean) {
 var value by remember { mutableStateOf(prefs.getBoolean(key, default)) }
 Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
  Text(label, modifier = Modifier.weight(1f))
  Switch(checked = value, onCheckedChange = {
   value = it
   prefs.edit().putBoolean(key, it).apply()
  })
 }
}
