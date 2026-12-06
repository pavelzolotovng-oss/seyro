package com.seyro.vpn

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
fun AppRouting(context: Context, modifier: Modifier = Modifier) {
 val prefs = remember { context.getSharedPreferences("vpn_settings", Context.MODE_PRIVATE) }
 var selected by remember { mutableStateOf(prefs.getStringSet("excluded_apps", emptySet())?.toSet() ?: emptySet()) }
 var search by remember { mutableStateOf("") }
 val apps = remember {
  val pm = context.packageManager
  pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
   .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
   .filter { it.first != context.packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
 }
 val cache = remember { LruCache<String, Bitmap>(64) }
 val pixels = with(LocalDensity.current) { 40.dp.roundToPx() }.coerceIn(1, 256)
 LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
 item {
 Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
 Text("Исключения приложений", style = MaterialTheme.typography.titleLarge)
 Text("Выбранные приложения исключаются из VPN при следующем подключении.")
 Text("Выбрано: " + selected.size)
 OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("Поиск приложения") }, singleLine = true, modifier = Modifier.fillMaxWidth())
 TextButton(onClick = { selected = emptySet(); prefs.edit().remove("excluded_apps").apply() }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { Text("Сбросить исключения", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
 }
 }
 items(apps.filter { it.second.contains(search, true) || it.first.contains(search, true) }, key = { it.first }) { (pkg, label) ->
  Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
   val bitmap by produceState<Bitmap?>(null, pkg, pixels) {
    val key = "$pkg:$pixels"
    value = cache.get(key) ?: withContext(Dispatchers.IO) {
     runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(pixels, pixels, Bitmap.Config.ARGB_8888) }.getOrNull()?.also { cache.put(key, it) }
    }
   }
   Box(Modifier.size(40.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
    val image = bitmap
    if (image != null) Image(image.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize().testTag("app-icon:$pkg"))
    else SeyroIcon(SeyroGlyph.SETTINGS, tint = MaterialTheme.colorScheme.onSurfaceVariant)
   }
   Column(Modifier.weight(1f)) {
    Text(label)
    Text(pkg, style = MaterialTheme.typography.bodySmall)
   }
   Checkbox(modifier = Modifier.testTag("app-exclusion:$pkg"), checked = pkg in selected, onCheckedChange = { checked ->
    selected = if (checked) selected + pkg else selected - pkg
    prefs.edit().putStringSet("excluded_apps", selected).apply()
   })
  }
 }
}

}
