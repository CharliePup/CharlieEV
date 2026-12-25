plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.charliepup.charlieev"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.charliepup.charlieev"
        minSdk = 31
        targetSdk = 35
        // Every build on GitHub gets the next number by itself, so the app can tell which is newer.
        val build = (findProperty("build") as String?)?.toInt() ?: 3
        versionCode = build
        versionName = "0.3.$build"
        // The 3D car needs native code: real phones, and the emulator GitHub tests on.
        ndk { abiFilters += (findProperty("abi") as String?)?.let { listOf(it) } ?: listOf("arm64-v8a", "x86_64") }
    }
    // One fixed test key for every build, so a new version installs over the old one and keeps the recordings.
    // It is not a secret and must not be used for a Play Store release.
    signingConfigs { getByName("debug") { storeFile = file("debug.keystore"); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" } }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
    androidResources { noCompress += listOf("glb", "hdr") }
    lint { abortOnError = false }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.car.app:app:1.4.0")
    implementation("androidx.car.app:app-projected:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // The 3D car, same versions as My IONIQ 5
    implementation("com.google.android.filament:filament-android:1.54.5")
    implementation("com.google.android.filament:gltfio-android:1.54.5")
    implementation("com.google.android.filament:filament-utils-android:1.54.5")
    // Optional way to install updates, as in CharlieAuto
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.car.app:app-testing:1.4.0")
    testImplementation("androidx.test:core:1.6.1")
}
