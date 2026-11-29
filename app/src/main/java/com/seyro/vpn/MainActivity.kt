package com.seyro.vpn
import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
object CoreEndpoints {
 const val SITE = "https://seyro.link"
 const val SUBSCRIPTIONS = "https://sub.seyro.link"
}
class MainActivity : ComponentActivity() {
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  setContent { MaterialTheme { Home { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CoreEndpoints.SITE))) } } }
 }
}
@Composable fun Home(openSite: () -> Unit) {
 Surface(modifier = Modifier.fillMaxSize()) {
  Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
   Text("SEYRO VPN", style = MaterialTheme.typography.headlineLarge)
   Text("Техническая сборка 2.0")
   Text("VPN-ядро пока не подключено")
   Button(onClick = {}, enabled = false) { Text("Подключиться") }
   OutlinedButton(onClick = openSite) { Text("Личный кабинет SEYRO") }
   Text("Маршрутизация РФ: в разработке")
  }
 }
}
