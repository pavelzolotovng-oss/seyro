package com.seyro.vpn

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun SubscriptionScreen(context: Context) {
 val prefs = remember { context.getSharedPreferences("subscription", Context.MODE_PRIVATE) }
 var saved by remember { mutableStateOf(prefs.contains("url")) }
 var url by remember { mutableStateOf("") }
 var message by remember { mutableStateOf("") }
 var confirmRemove by remember { mutableStateOf(false) }
 var invalid by remember { mutableStateOf(false) }
 Text("Подписка SEYRO", style = MaterialTheme.typography.titleLarge)
 Text(if (saved) "Ссылка сохранена" else "Подписка не добавлена")
 OutlinedTextField(value = url, onValueChange = { url = it; message = ""; invalid = false },
  label = { Text("Ссылка подписки") }, singleLine = true, isError = invalid,
  visualTransformation = PasswordVisualTransformation(),
  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
  modifier = Modifier.fillMaxWidth())
 Button(onClick = {
  val candidate = url.trim()
  val valid = runCatching {
   val parsed = java.net.URI(candidate)
   parsed.scheme == "https" && parsed.host.equals("sub.seyro.link", true) &&
    parsed.userInfo == null && parsed.fragment == null && (parsed.port == -1 || parsed.port == 443) &&
    !parsed.rawPath.isNullOrBlank() && parsed.rawPath != "/"
  }.getOrDefault(false)
  if (valid) {
   prefs.edit().putString("url", candidate).apply()
   saved = true
   url = ""
   message = "Ссылка сохранена. Загрузка серверов пока не подключена."
  } else { invalid = true; message = "Введите HTTPS-ссылку подписки SEYRO." }
 }, enabled = url.isNotBlank()) { Text("Сохранить") }
 if (saved) OutlinedButton(onClick = { confirmRemove = true }) { Text("Удалить подписку") }
 if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false },
  title = { Text("Удалить подписку?") },
  text = { Text("Сохранённая ссылка будет удалена с этого устройства.") },
  confirmButton = { TextButton(onClick = {
   prefs.edit().remove("url").apply()
   saved = false
   confirmRemove = false
   message = "Подписка удалена"
  }) { Text("Удалить") } },
  dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Отмена") } })
 if (message.isNotEmpty()) Text(message)
 OutlinedButton(onClick = {
  runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CoreEndpoints.SITE))) }
   .onFailure { message = "Не удалось открыть личный кабинет" }
 }) { Text("Личный кабинет") }
 Text("Срок действия и список серверов появятся после подключения CORE.", style = MaterialTheme.typography.bodySmall)
}
