// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val keys = Properties().apply { rootProject.file("firma.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
android {
    namespace = "it.vale.screencontroller"
    compileSdk = 35
    defaultConfig { applicationId = "it.vale.screencontroller"; minSdk = 30; targetSdk = 35; versionCode = 3; versionName = "2.1"; ndk { abiFilters += "arm64-v8a" } }
    signingConfigs { if (keys.isNotEmpty()) create("release") {
        storeFile = rootProject.file(keys.getProperty("file")); storePassword = keys.getProperty("password")
        keyAlias = keys.getProperty("alias", "timone"); keyPassword = keys.getProperty("password") } }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.findByName("release") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    // The tunnels are programs, not libraries: Android must unpack them to run them.
    packaging { jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" } }
    buildFeatures { compose = true }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.systemProperty("roborazzi.test.record", "true") } } }
    lint { checkReleaseBuilds = false }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.0")
}
