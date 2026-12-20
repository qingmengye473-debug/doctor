plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
val signingStorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val signingStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val signingKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val signingKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")

android {
    namespace = "com.qingmengye.doctor"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.qingmengye.doctor"
        minSdk = 26
        targetSdk = 35
        versionCode = 1000 + ciRunNumber
        versionName = "0.1.$ciRunNumber"
    }
    signingConfigs {
        create("stable") {
            storeFile = file(requireNotNull(signingStorePath) { "ANDROID_KEYSTORE_PATH is required" })
            storePassword = requireNotNull(signingStorePassword) { "ANDROID_KEYSTORE_PASSWORD is required" }
            keyAlias = requireNotNull(signingKeyAlias) { "ANDROID_KEY_ALIAS is required" }
            keyPassword = requireNotNull(signingKeyPassword) { "ANDROID_KEY_PASSWORD is required" }
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("stable") }
        getByName("release") { signingConfig = signingConfigs.getByName("stable") }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
