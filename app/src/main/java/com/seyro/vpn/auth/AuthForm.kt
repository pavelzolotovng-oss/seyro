package com.seyro.vpn.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun AuthForm(registration: Boolean, onBack: () -> Unit, onSwitch: () -> Unit,
    onSubmit: (String, String) -> Unit, available: Boolean = false) {
    var email by remember { mutableStateOf("") }
    var password by remember(registration) { mutableStateOf("") }
    var confirmation by remember(registration) { mutableStateOf("") }
    val valid = android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() &&
        password.isNotEmpty() && (!registration || password == confirmation)
    Column(Modifier.fillMaxWidth().widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (registration) "Регистрация" else "Вход в аккаунт", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth().testTag("auth_email"),
            label = { Text("Электронная почта") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().testTag("auth_password"),
            label = { Text("Пароль") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (registration) {
            OutlinedTextField(confirmation, { confirmation = it }, Modifier.fillMaxWidth().testTag("auth_confirmation"),
                label = { Text("Повторите пароль") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = confirmation.isNotEmpty() && confirmation != password)
            if (confirmation.isNotEmpty() && confirmation != password) Text("Пароли не совпадают", color = MaterialTheme.colorScheme.error)
        }
        if (!available) Text("Авторизация пока недоступна: подключение к CORE не настроено.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { if (available && valid) onSubmit(email.trim(), password) },
            enabled = available && valid, modifier = Modifier.fillMaxWidth().testTag("auth_submit").heightIn(min = 48.dp)) {
            Text(if (registration) "Создать аккаунт" else "Войти")
        }
        TextButton(onClick = onSwitch, modifier = Modifier.fillMaxWidth().testTag("auth_switch")) {
            Text(if (registration) "Уже есть аккаунт? Войти" else "Создать аккаунт")
        }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Назад") }
    }
}
