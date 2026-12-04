package com.seyro.vpn.account
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun TariffScreen(tariffs: List<AccountTariff>, onSelect: (AccountTariff) -> Unit, onBack: () -> Unit,
    loading: Boolean = false, error: String? = null, onRetry: () -> Unit = {}) {
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Тарифы", style = MaterialTheme.typography.headlineSmall) }
        if (loading) item { CircularProgressIndicator(); Text("Загрузка тарифов…") }
        if (error != null) item { Text(error); OutlinedButton(onClick = onRetry) { Text("Повторить") } }
        if (!loading && error == null && tariffs.isEmpty()) item { Text("Нет доступных тарифов") }
        items(tariffs, key = { it.id }) { tariff ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tariff.title, style = MaterialTheme.typography.titleLarge)
                    if (tariff.trial) Text("Тестовый тариф")
                    if (tariff.description.isNotBlank()) Text(tariff.description)
                    tariff.price?.let { Text("$it ${tariff.currency.orEmpty()}", style = MaterialTheme.typography.headlineSmall) }
                    tariff.durationDays?.let { Text("Срок: $it дн.") }
                    if (tariff.durationDays != null) Text(tariff.trafficLimitBytes?.let { "Трафик: $it байт" } ?: "Трафик: без лимита")
                }
            }
        }
        item { TextButton(onClick = onBack) { Text("Назад") } }
    }
}
