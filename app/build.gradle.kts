plugins {
    id("com.android.application"); id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose"); id("com.google.devtools.ksp")
}
android {
    namespace = "br.avalia99"; compileSdk = 35
    defaultConfig { applicationId = "br.avalia99"; minSdk = 29; targetSdk = 35; versionCode = 10; versionName = "1.9"; ndk { abiFilters += "arm64-v8a" } }
    signingConfigs { getByName("debug") {
        storeFile = file("avalia.p12"); storeType = "pkcs12"
        storePassword = "android123"; keyAlias = "avalia"; keyPassword = "android123"
    } }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
