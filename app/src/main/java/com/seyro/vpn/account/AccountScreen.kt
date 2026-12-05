package com.seyro.vpn.account

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

sealed interface AccountState {
    object SignedOut : AccountState
    object Loading : AccountState
    data class SignedIn(val displayName: String, val tariff: String, val expiresAt: String?) : AccountState
    data class Failure(val message: String) : AccountState
}

@Composable
fun AccountScreen(state: AccountState, onTelegram: () -> Unit, onTariffs: () -> Unit, onLogout: () -> Unit, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Личный кабинет", modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, softWrap = true)
        when (state) {
            AccountState.SignedOut -> {
                Text("Войдите или зарегистрируйтесь через Telegram")
                Button(onClick = onTelegram, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
                    Text("Продолжить через Telegram", modifier = Modifier.fillMaxWidth(), softWrap = true, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            AccountState.Loading -> CircularProgressIndicator()
            is AccountState.SignedIn -> {
                Text(state.displayName)
                Text("Тариф: " + state.tariff)
                state.expiresAt?.let { Text("Действует до: " + it) }
                Button(onClick = onTariffs, modifier = Modifier.fillMaxWidth()) { Text("Выбрать тариф") }
                OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) { Text("Выйти") }
            }
            is AccountState.Failure -> {
                Text(state.message)
                OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Повторить") }
            }
        }
    }
}
