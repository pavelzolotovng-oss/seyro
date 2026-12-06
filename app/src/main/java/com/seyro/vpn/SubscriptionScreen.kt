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
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
  val announce = SubscriptionMetadata.decode(metadata.optString("announce"))
  val tariff = Regex("(?i)(?:ваш\\s+)?тариф\\s*[:—-]?\\s*[«\"]([^»\"\\n]+)[»\"]").find(announce)?.groupValues?.get(1)?.trim()
  // Recognize only the existing complete CORE templates; custom notices stay verbatim.
  val notice = when {
   announce == "⚠️ Доступ заблокирован. Обратитесь в поддержку. 🛡️" -> "admin"
   announce == "⏳ Подписка неактивна. Проверьте её в личном кабинете." -> "inactive"
   announce == "💡 Нет активной подписки. Выберите тариф в личном кабинете." -> "none"
   announce == "⏳ Срок подписки истёк. Продлите подписку в личном кабинете." -> "time"
   announce == "🔥 Лимит трафика исчерпан. Продлите подписку в личном кабинете." -> "traffic"
   announce.startsWith("💎 Добро пожаловать, ") && announce.endsWith("! VIP-доступ активен. ⭐") -> "vip"
   announce.startsWith("✅ Добро пожаловать, ") && announce.endsWith("» активен. 🎉") && tariff != null -> "active"
   else -> null
  }
  val status = when {
   notice == "admin" -> "Доступ заблокирован"
   notice == "inactive" -> "Подписка неактивна"
   notice == "none" -> "Нет активной подписки"
   expired || notice == "time" -> "Срок подписки истёк"
   exhausted || notice == "traffic" -> "Лимит трафика исчерпан"
   notice == "vip" -> "VIP-доступ активен"
   active -> "Подписка активна"
   else -> "Статус подписки неизвестен"
  }
  val accent = when (status) {
   "Подписка активна" -> Color(0xFF15966B)
   "VIP-доступ активен" -> Color(0xFFB18A36)
   "Доступ заблокирован", "Лимит трафика исчерпан" -> MaterialTheme.colorScheme.error
   "Срок подписки истёк", "Подписка неактивна" -> Color(0xFFB88732)
   else -> MaterialTheme.colorScheme.onSurfaceVariant
  }
  val date = expiry?.let { java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it * 1000)) }
  val noticeText = when (notice) {
   "admin" -> "Обратитесь в поддержку."
   "inactive" -> "Проверьте её в личном кабинете."
   "none" -> "Выберите тариф в личном кабинете."
   "time", "traffic" -> "Продлите подписку в личном кабинете."
   "active" -> announce.removePrefix("✅ ").removeSuffix(" 🎉")
   "vip" -> announce.removePrefix("💎 ").removeSuffix(" ⭐")
   else -> announce
  }
  SubscriptionPanel(accent.copy(alpha = 0.6f)) {
   Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Surface(shape = CircleShape, color = accent.copy(alpha = 0.15f), modifier = Modifier.size(44.dp)) {
     Box(contentAlignment = Alignment.Center) {
      Text(when (status) { "Подписка активна" -> "✓"; "VIP-доступ активен" -> "◇"; else -> "!" }, color = accent, style = MaterialTheme.typography.headlineSmall)
     }
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
     Text(status, color = accent, style = MaterialTheme.typography.titleMedium)
     if (noticeText.isNotBlank()) Text(noticeText, style = MaterialTheme.typography.bodyMedium)
    }
   }
  }
  SubscriptionPanel {
   Text("Тариф и срок действия", style = MaterialTheme.typography.titleMedium)
   Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f)) {
     Text("Тариф", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
     Text(tariff ?: if (notice == "vip") "VIP" else "—", style = MaterialTheme.typography.titleLarge)
    }
    Column(Modifier.weight(1f)) {
     Text("Осталось", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
     Text(expiry?.let { "${kotlin.math.ceil((it * 1000 - now).coerceAtLeast(0L) / 86400000.0).toLong()} дн." } ?: "—", style = MaterialTheme.typography.titleLarge)
    }
   }
   HorizontalDivider()
   Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Действует до", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
    Text(date ?: "—", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
   }
  }
  SubscriptionPanel {
   Text("Интернет-трафик", style = MaterialTheme.typography.titleMedium)
   val fraction = if (used != null && total != null && total > 0) (used / total).coerceIn(0.0, 1.0).toFloat() else null
   val animatedFraction by animateFloatAsState(fraction ?: 0f, tween(650), label = "traffic usage")
   val primary = MaterialTheme.colorScheme.primary
   val track = MaterialTheme.colorScheme.surfaceVariant
   Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Box(Modifier.size(100.dp), contentAlignment = Alignment.Center) {
     Canvas(Modifier.fillMaxSize().padding(6.dp)) {
      val stroke = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
      drawCircle(track, radius = (size.minDimension - stroke.width) / 2f, style = stroke)
      val inset = stroke.width / 2f
      if (animatedFraction > 0f) drawArc(primary, -90f, animatedFraction * 360f, false, topLeft = Offset(inset, inset), size = Size(size.width - stroke.width, size.height - stroke.width), style = stroke)
     }
     Text(if (total == 0L) "∞" else fraction?.let { "${(it * 100).toInt()}%" } ?: "—", style = MaterialTheme.typography.headlineSmall)
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
     Text("Использовано", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
     Text((used?.let { gb(it) } ?: "—") + " / " + (total?.let { if (it == 0L) "Безлимит" else gb(it.toDouble()) } ?: "—"), style = MaterialTheme.typography.titleMedium)
     Text("Доступно", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
     Text(if (total == 0L) "Безлимит" else if (total != null && used != null) gb((total - used).coerceAtLeast(0.0)) else "—", color = primary, style = MaterialTheme.typography.titleLarge)
    }
   }
  }
  SubscriptionPanel {
   Text("Синхронизация", style = MaterialTheme.typography.titleMedium)
   Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Интервал обновления", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
    Text(metadata.optString("profile-update-interval").toLongOrNull()?.takeIf { it > 0 }?.let { "$it ч" } ?: "—", style = MaterialTheme.typography.bodySmall)
   }
   HorizontalDivider()
   Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Последнее обновление", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
    Text(if (updated > 0L) java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(updated)) else "—", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
   }
  }
 }

 if (!saved) {
 OutlinedTextField(value = url, onValueChange = { url = it; message = ""; invalid = false },
  label = { Text("Ссылка подписки") }, singleLine = false, maxLines = 3, isError = invalid,
  visualTransformation = PasswordVisualTransformation(),
  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
  modifier = Modifier.fillMaxWidth())
 Button(onClick = {
  val candidate = url.trim()
  val valid = SubscriptionClient.validUrl(candidate)
  if (valid) {
   refresh(candidate)
  } else { invalid = true; message = "Введите HTTPS-ссылку подписки SEYRO." }
 }, enabled = url.isNotBlank() && !loading, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
  Text("Сохранить", modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, softWrap = true)
 }
 }
 if (saved) Button(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp), enabled = !loading, onClick = { prefs.getString("url", null)?.let { refresh(it) } ?: run { message = "Не удалось прочитать подписку. Проверьте сохранённые данные." } }) { Text("Обновить подписку", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
 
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
 }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { Text(if (saved) "Личный кабинет" else "Зарегистрироваться", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
 if (!saved) OutlinedButton(onClick = {
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/seyro_vpn_bot?start=hello"))) }
   .onFailure { message = "Не удалось открыть Telegram" }
 }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) { Text("Регистрация через Telegram", Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
 if (saved) TextButton(modifier = Modifier.fillMaxWidth(), enabled = !loading, onClick = { confirmRemove = true }) { Text("Удалить подписку", color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun SubscriptionPanel(border: Color = MaterialTheme.colorScheme.outlineVariant, content: @Composable ColumnScope.() -> Unit) {
 OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
  colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
  border = BorderStroke(1.dp, border)) {
  Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
 }
}
