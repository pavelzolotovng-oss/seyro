package com.seyro.vpn.account
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun TariffScreen(tariffs: List<AccountTariff>, onSelect: (AccountTariff) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Выбор тарифа", style = MaterialTheme.typography.headlineSmall)
        if (tariffs.isEmpty()) Text("Каталог тарифов пока недоступен")
        tariffs.forEach { tariff ->
            OutlinedButton(onClick = { onSelect(tariff) }, modifier = Modifier.fillMaxWidth()) {
                Text(tariff.title + if (tariff.trial) " — тестовый" else "")
            }
        }
        TextButton(onClick = onBack) { Text("Назад") }
    }
}
