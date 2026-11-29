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
    val links = withContext(Dispatchers.IO) { SubscriptionClient.fetch(context, candidate) }
    store.replace(candidate, links)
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
 Text("Подписка SEYRO", style = MaterialTheme.typography.titleLarge)
 Text(if (saved) "Ссылка сохранена" else "Подписка не добавлена")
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
 }, enabled = url.isNotBlank() && !loading) { Text("Сохранить") }
 if (saved) Button(enabled = !loading, onClick = { prefs.getString("url", null)?.let { refresh(it) } }) { Text("Обновить подписку") }
 if (saved) OutlinedButton(enabled = !loading, onClick = { confirmRemove = true }) { Text("Удалить подписку") }
 if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false },
  title = { Text("Удалить подписку?") },
  text = { Text("Сохранённая ссылка будет удалена с этого устройства.") },
  confirmButton = { TextButton(onClick = {
   store.clear()
   saved = false
   confirmRemove = false
   message = "Подписка удалена"
  }) { Text("Удалить") } },
  dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Отмена") } })
 if (message.isNotEmpty()) Text(message)
 OutlinedButton(onClick = {
  val link = prefs.getString("url", null)?.takeIf { SubscriptionClient.validUrl(it) }
  val destination = link ?: "https://seyro.link/account.php"
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(destination))) }
   .onFailure { message = "Не удалось открыть личный кабинет" }
 }, modifier = Modifier.fillMaxWidth()) { Text(if (saved) "Личный кабинет" else "Зарегистрироваться") }
 if (!saved) OutlinedButton(onClick = {
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/seyro_vpn_bot?start=hello"))) }
   .onFailure { message = "Не удалось открыть Telegram" }
 }, modifier = Modifier.fillMaxWidth()) { Text("Регистрация через Telegram") }
 Text("Список серверов доступен во вкладке «Серверы».", style = MaterialTheme.typography.bodySmall)
}
