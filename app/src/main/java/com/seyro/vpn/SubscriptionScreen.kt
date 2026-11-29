package com.seyro.vpn

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun SubscriptionScreen(context: Context) {
 val prefs = remember { context.getSharedPreferences("subscription", Context.MODE_PRIVATE) }
 val store = remember { ServerStore(context) }
 val scope = rememberCoroutineScope()
 var info by remember { mutableStateOf(prefs.getString("subscription_info", null)) }
 var profileTitle by remember { mutableStateOf(prefs.getString("profile_title", null)) }
 var metadata by remember { mutableStateOf(SubscriptionMetadata.read(prefs)) }
 var updated by remember { mutableStateOf(prefs.getLong("updated_at", 0L)) }
 var count by remember { mutableStateOf(store.servers().size) }
 var loading by remember { mutableStateOf(false) }
 var saved by remember { mutableStateOf(prefs.contains("url")) }
 var url by remember { mutableStateOf("") }
 var message by remember { mutableStateOf("") }
 var confirmRemove by remember { mutableStateOf(false) }
 var invalid by remember { mutableStateOf(false) }
 fun refresh(candidate: String) {
  if (loading) return
  loading = true
  Diagnostics.record(context, Diagnostics.Event.SUB_START)
  message = "Загрузка серверов…"
  scope.launch {
   try {
    val result = withContext(Dispatchers.IO) { SubscriptionClient.fetchDetails(context, candidate) }
    val links = result.links
    store.replace(candidate, links, result)
    metadata = SubscriptionMetadata.read(prefs)
    info = result.info
    profileTitle = result.title
    updated = prefs.getLong("updated_at", 0L)
    count = links.size
    Diagnostics.record(context, Diagnostics.Event.SUB_OK, links.size)
    saved = true
    url = ""
    message = "Загружено серверов: " + links.size
   } catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
   } catch (failure: Exception) {
    Diagnostics.record(context, Diagnostics.Event.SUB_FAIL)
    message = SubscriptionClient.errorReason(failure) + ". Предыдущий список сохранён."
   } finally { loading = false }
  }
 }
 Text("Подписка", style = MaterialTheme.typography.titleLarge)
 if (!saved) Text("Добавьте подписку или зарегистрируйтесь", color = MaterialTheme.colorScheme.onSurfaceVariant)
 if (saved) {
  val fields = info.orEmpty().split(';').mapNotNull { part ->
   val pair = part.trim().split('=', limit = 2)
   if (pair.size == 2) pair[1].trim().toLongOrNull()?.takeIf { it >= 0 }?.let { pair[0].trim().lowercase(java.util.Locale.ROOT) to it } else null
  }.toMap()
  val upload = fields["upload"]
  val download = fields["download"]
  val total = fields["total"]
  val expiry = fields["expire"]?.takeIf { it in 1..253402300799L }
  fun gb(bytes: Double) = String.format(java.util.Locale.getDefault(), "%.2f ГБ", bytes / 1_073_741_824.0)
  Card(Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
   Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val title = profileTitle?.let { SubscriptionMetadata.decode(it) }
    Text(title?.take(100)?.takeIf { it.isNotBlank() } ?: "Подписка", style = MaterialTheme.typography.titleMedium)
    Text("Окончание: " + (expiry?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it * 1000)) } ?: "Нет данных"))
    if (expiry != null) Text(if (expiry * 1000 <= System.currentTimeMillis()) "Срок истёк" else "Осталось дней: " + kotlin.math.ceil((expiry * 1000 - System.currentTimeMillis()) / 86400000.0).toLong())
    HorizontalDivider()
    Text("Трафик", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    if (upload != null && download != null) Text("Использовано: " + gb(upload.toDouble() + download.toDouble()))
    Text("Лимит: " + (total?.let { if (it == 0L) "Безлимит" else gb(it.toDouble()) } ?: "Нет данных"))
    if (upload != null && download != null && total != null && total > 0L) {
     val used = upload.toDouble() + download.toDouble()
     val fraction = (used / total).coerceIn(0.0, 1.0).toFloat()
     Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
      Text("Израсходовано", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(String.format(java.util.Locale.getDefault(), "%.1f %%", used / total * 100), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)
     }
     Surface(modifier = Modifier.fillMaxWidth().height(12.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) {
      Box(Modifier.fillMaxSize()) {
       if (fraction > 0f) Surface(modifier = Modifier.fillMaxHeight().fillMaxWidth(fraction), shape = androidx.compose.foundation.shape.RoundedCornerShape(50), color = MaterialTheme.colorScheme.primary) {}
      }
     }
     Text("Осталось: " + gb((total - used).coerceAtLeast(0.0)))
    }
    HorizontalDivider()
    val announce = SubscriptionMetadata.decode(metadata.optString("announce"))
    if (announce.isNotBlank()) {
     val greeting = announce.replace(Regex("(?i)\\s*[,.;—-]?\\s*(?=ваш\\s+тариф)"), "\n").trim()
     Text(greeting, style = MaterialTheme.typography.bodyMedium)
    }
    Text("Интервал обновления: " + SubscriptionMetadata.intervalMillis(metadata) / 3600000L + " ч")
    Text("Профилей: $count")
    if (updated > 0L) Text("Обновлено: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(updated)))
   }
  }
 }

 if (!saved) {
 OutlinedTextField(value = url, onValueChange = { url = it; message = ""; invalid = false },
  label = { Text("Ссылка подписки") }, singleLine = true, isError = invalid,
  visualTransformation = PasswordVisualTransformation(),
  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
  modifier = Modifier.fillMaxWidth())
 Button(onClick = {
  val candidate = url.trim()
  val valid = SubscriptionClient.validUrl(candidate)
  if (valid) {
   refresh(candidate)
  } else { invalid = true; message = "Введите HTTPS-ссылку подписки SEYRO." }
 }, enabled = url.isNotBlank() && !loading, modifier = Modifier.fillMaxWidth()) { Text("Сохранить") }
 }
 if (saved) Button(modifier = Modifier.fillMaxWidth(), enabled = !loading, onClick = { prefs.getString("url", null)?.let { refresh(it) } }) { Text("Обновить подписку") }
 
 if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false },
  title = { Text("Удалить подписку?") },
  text = { Text("Сохранённая ссылка будет удалена с этого устройства.") },
  confirmButton = { TextButton(onClick = {
   store.clear()
   prefs.edit().remove("subscription_info").remove("profile_title").apply()
   metadata = org.json.JSONObject()
   info = null
   profileTitle = null
   saved = false
   confirmRemove = false
   message = "Подписка удалена"
  }) { Text("Удалить") } },
  dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Отмена") } })
 if (message.isNotEmpty()) Text(message)
 OutlinedButton(onClick = {
  val link = prefs.getString("url", null)?.takeIf { SubscriptionClient.validUrl(it) }
  val destination = SubscriptionMetadata.trustedUrl(metadata.optString("profile-web-page-url")) ?: link ?: "https://seyro.link/account.php"
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(destination))) }
   .onFailure { message = "Не удалось открыть личный кабинет" }
 }, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "Личный кабинет" else "Зарегистрироваться") }
 if (!saved) OutlinedButton(onClick = {
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/seyro_vpn_bot?start=hello"))) }
   .onFailure { message = "Не удалось открыть Telegram" }
 }, modifier = Modifier.fillMaxWidth()) { Text("Регистрация через Telegram") }
 if (saved) TextButton(modifier = Modifier.fillMaxWidth(), enabled = !loading, onClick = { confirmRemove = true }) { Text("Удалить подписку", color = MaterialTheme.colorScheme.error) }
}
