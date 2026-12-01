plugins {
 id("com.android.application") version "8.7.3"
 id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
 namespace = "com.xiptvplay.universalremote"
 compileSdk = 35
 defaultConfig {
  applicationId = "com.xiptvplay.universalremote"
  minSdk = 23
  targetSdk = 35
  versionCode = 1
  versionName = "0.1.0"
 }
}
dependencies { implementation("com.squareup.okhttp3:okhttp:4.12.0") }
