package com.seyro.vpn

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

@Composable
fun AppRouting(context: Context) {
 val prefs = remember { context.getSharedPreferences("vpn_settings", Context.MODE_PRIVATE) }
 var selected by remember { mutableStateOf(prefs.getStringSet("excluded_apps", emptySet())?.toSet() ?: emptySet()) }
 var search by remember { mutableStateOf("") }
 val apps = remember {
  val pm = context.packageManager
  pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
   .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
   .filter { it.first != context.packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
 }
 Text("Исключения приложений", style = MaterialTheme.typography.titleLarge)
 Text("Выбранные приложения будут работать напрямую после подключения VPN-ядра.")
 Text("Выбрано: " + selected.size)
 OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("Поиск приложения") }, singleLine = true, modifier = Modifier.fillMaxWidth())
 TextButton(onClick = { selected = emptySet(); prefs.edit().remove("excluded_apps").apply() }) { Text("Сбросить исключения") }
 apps.filter { it.second.contains(search, true) || it.first.contains(search, true) }.forEach { (pkg, label) ->
  Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
   Column(Modifier.weight(1f)) {
    Text(label)
    Text(pkg, style = MaterialTheme.typography.bodySmall)
   }
   Checkbox(checked = pkg in selected, onCheckedChange = { checked ->
    selected = if (checked) selected + pkg else selected - pkg
    prefs.edit().putStringSet("excluded_apps", selected).apply()
   })
  }
 }
}
