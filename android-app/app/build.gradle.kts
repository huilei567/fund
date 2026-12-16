import java.util.Properties

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.plugin.compose")
  id("org.jetbrains.kotlin.plugin.serialization")
}

val local = Properties().apply {
  rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}
val keys = listOf("fundBandStoreFile", "fundBandStorePassword", "fundBandKeyAlias", "fundBandKeyPassword")
val hasSigning = keys.all { !local.getProperty(it).isNullOrBlank() }
val demo = providers.gradleProperty("fundBandDemo").orElse("false").map(String::toBoolean)

android {
  namespace = "com.huilei567.fundband"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.huilei567.fundband"
    minSdk = 26
    targetSdk = 36
    versionCode = 18
    versionName = "1.0.17"
    buildConfigField("boolean", "DEMO", demo.get().toString())
  }
  if (hasSigning) {
    signingConfigs.create("fundBand") {
      storeFile = rootProject.file(local.getProperty("fundBandStoreFile"))
      storePassword = local.getProperty("fundBandStorePassword")
      keyAlias = local.getProperty("fundBandKeyAlias")
      keyPassword = local.getProperty("fundBandKeyPassword")
    }
  }
  buildTypes.named("release") {
    signingConfig = signingConfigs.findByName("fundBand")
  }
  // debug 也用同一套证书：debug / release 可以互相覆盖安装，不必每次先卸载
  if (hasSigning) {
    buildTypes.named("debug") {
      signingConfig = signingConfigs.findByName("fundBand")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

require(!gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) } || (hasSigning && !demo.get())) {
  "Release requires a FundBand signing key in local.properties and real data mode."
}

kotlin { jvmToolchain(17) }

dependencies {
  implementation(files("libs/xms-wearable-lib_1.4_release.aar"))

  val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
  implementation(composeBom)
  implementation("androidx.core:core-ktx:1.18.0")
  implementation("androidx.activity:activity-compose:1.13.0")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-core")
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.ui:ui-tooling-preview")
  debugImplementation("androidx.compose.ui:ui-tooling")
  implementation("androidx.work:work-runtime:2.11.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
  implementation("com.squareup.okhttp3:okhttp:5.4.0")
  testImplementation("junit:junit:4.13.2")
}
