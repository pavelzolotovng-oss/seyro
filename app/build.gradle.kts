plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
}
android {
 namespace = "com.seyro.vpn"
 compileSdk = 35
 defaultConfig { applicationId = "com.seyro.vpn"; minSdk = 26; targetSdk = 35; versionCode = (System.getenv("SEYRO_VERSION_CODE") ?: "2").toInt(); versionName = "2.0." + versionCode + "-alpha" }
 val signingPath = System.getenv("SEYRO_KEYSTORE")
 if (!signingPath.isNullOrBlank()) {
  signingConfigs.create("seyro") {
   storeFile = file(signingPath)
   storePassword = System.getenv("SEYRO_STORE_PASSWORD")
   keyAlias = System.getenv("SEYRO_KEY_ALIAS")
   keyPassword = System.getenv("SEYRO_KEY_PASSWORD")
  }
  buildTypes.getByName("release").signingConfig = signingConfigs.getByName("seyro")
 }
 buildFeatures { compose = true }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies {
 testImplementation("junit:junit:4.13.2")
 testImplementation("org.json:json:20240303")
 implementation("androidx.activity:activity-compose:1.10.1")
 implementation(platform("androidx.compose:compose-bom:2025.02.00"))
 implementation("androidx.compose.material3:material3")
}
