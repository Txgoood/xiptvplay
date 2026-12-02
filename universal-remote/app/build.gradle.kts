plugins {
 id("com.android.application") version "8.7.3"
 id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
 namespace = "com.xiptvplay.universalremote"
 compileSdk = 35
 compileOptions {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
 }
 buildFeatures { buildConfig = true }
 defaultConfig {
  applicationId = "com.xiptvplay.universalremote"
  minSdk = 23
  targetSdk = 35
  versionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull() ?: 1
  versionName = "1.0.0-rc7"
 }
}
kotlin { jvmToolchain(17) }
dependencies { implementation("com.squareup.okhttp3:okhttp:4.12.0"); testImplementation("junit:junit:4.13.2"); testImplementation("org.json:json:20240303") }
