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
 val prefs = remember { SubscriptionStorage(context) }
 val store = remember { ServerStore(context) }
 val scope = rememberCoroutineScope()
 var info by remember { mutableStateOf(prefs.getString("subscription_info", null)) }
 var metadata by remember { mutableStateOf(SubscriptionMetadata.read(prefs)) }
 var updated by remember { mutableStateOf(prefs.getLong("updated_at", 0L)) }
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
    updated = prefs.getLong("updated_at", 0L)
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
  fun gb(bytes: Double) = String.format(java.util.Locale.getDefault(), "%.1f ГБ", bytes / 1_073_741_824.0)
  val now = System.currentTimeMillis()
  val used = if (upload != null && download != null) upload.toDouble() + download.toDouble() else null
  val expired = expiry != null && expiry * 1000 <= now
  val exhausted = total != null && total > 0 && used != null && used >= total
  val active = !expired && !exhausted && expiry != null
  val status = when {
   expired -> "Срок подписки истёк"
   exhausted -> "Лимит трафика исчерпан"
   active -> "Подписка активна"
   else -> "Статус подписки неизвестен"
  }
  val accent = if (active) androidx.compose.ui.graphics.Color(0xFF15966B) else if (expired || exhausted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
  val date = expiry?.let { java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it * 1000)) }
  val announce = SubscriptionMetadata.decode(metadata.optString("announce"))
  val tariff = Regex("(?i)(?:ваш\\s+)?тариф\\s*[:—-]?\\s*[«\"]([^»\"\\n]+)[»\"]").find(announce)?.groupValues?.get(1)?.trim()
  Card(Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
   colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
   border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.25f))) {
   Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
     Surface(shape = androidx.compose.foundation.shape.CircleShape, color = accent, modifier = Modifier.size(44.dp)) {
      Box(contentAlignment = androidx.compose.ui.Alignment.Center) { Text(if (active) "✓" else "!", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.headlineSmall) }
     }
     Column(Modifier.weight(1f)) {
      Text(status, color = accent, style = MaterialTheme.typography.titleLarge)
      Text(tariff?.takeIf { it.isNotBlank() }?.let { "Тариф «$it»" } ?: "Тариф не указан", color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(date?.let { "Действует до $it" } ?: "Срок не указан", style = MaterialTheme.typography.bodySmall)
     }
    }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
     Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text("Осталось", color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(expiry?.let { "${kotlin.math.ceil((it * 1000 - now).coerceAtLeast(0L) / 86400000.0).toLong()} дн." } ?: "—", style = MaterialTheme.typography.headlineSmall)
     }
     Column(Modifier.weight(1.35f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text("Использовано", color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text((used?.let { gb(it) } ?: "—") + " / " + (total?.let { if (it == 0L) "Безлимит" else gb(it.toDouble()) } ?: "—"), style = MaterialTheme.typography.titleMedium)
      if (used != null && total != null && total > 0L) {
       val fraction = (used / total).coerceIn(0.0, 1.0).toFloat()
       LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
       Text("${(used / total * 100).toInt()}% лимита · осталось " + gb((total - used).coerceAtLeast(0.0)), style = MaterialTheme.typography.bodySmall)
      }
     }
    }
    if (announce.isNotBlank()) {
     HorizontalDivider()
     Text(announce, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
     Text("Интервал обновления", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
     Text((metadata.optString("profile-update-interval").toLongOrNull()?.takeIf { it > 0 }?.let { "$it ч" } ?: "Не указан"), style = MaterialTheme.typography.bodySmall)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
     Text("Последнее обновление", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
     Text(if (updated > 0L) java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(updated)) else "—", style = MaterialTheme.typography.bodySmall)
    }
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
 if (saved) Button(modifier = Modifier.fillMaxWidth(), enabled = !loading, onClick = { prefs.getString("url", null)?.let { refresh(it) } ?: run { message = "Не удалось прочитать подписку. Проверьте сохранённые данные." } }) { Text("Обновить подписку") }
 
 if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false },
  title = { Text("Удалить подписку?") },
  text = { Text("Сохранённая ссылка будет удалена с этого устройства.") },
  confirmButton = { TextButton(onClick = {
   if (runCatching { store.clear() }.isFailure) { message = "Не удалось удалить подписку"; return@TextButton }
   metadata = org.json.JSONObject()
   info = null
   saved = false
   confirmRemove = false
   message = "Подписка удалена"
  }) { Text("Удалить") } },
  dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Отмена") } })
 if (message.isNotEmpty()) Text(message)
 OutlinedButton(onClick = {
  val destination = SubscriptionMetadata.trustedUrl(metadata.optString("profile-web-page-url")) ?: "https://seyro.link/account.php"
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(destination))) }
   .onFailure { message = "Не удалось открыть личный кабинет" }
 }, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "Личный кабинет" else "Зарегистрироваться") }
 if (!saved) OutlinedButton(onClick = {
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/seyro_vpn_bot?start=hello"))) }
   .onFailure { message = "Не удалось открыть Telegram" }
 }, modifier = Modifier.fillMaxWidth()) { Text("Регистрация через Telegram") }
 if (saved) TextButton(modifier = Modifier.fillMaxWidth(), enabled = !loading, onClick = { confirmRemove = true }) { Text("Удалить подписку", color = MaterialTheme.colorScheme.error) }
}
