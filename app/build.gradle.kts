import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.ethanscanner.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.ethanscanner.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 6
        versionName = "1.4.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // For the Play Store, put your own key in keystore.properties (never commit it).
    // Without it, release builds use the debug key: fine for trying on a phone, not for publishing.
    val keyFile = rootProject.file("keystore.properties")
    signingConfigs {
        if (keyFile.exists()) create("store") {
            val p = Properties().apply { keyFile.inputStream().use(::load) }
            storeFile = rootProject.file(p.getProperty("storeFile")); storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias"); keyPassword = p.getProperty("keyPassword")
        }
    }
    buildTypes {
        // Test builds are an app of their own, so testing on a phone never touches the real vault.
        debug { applicationIdSuffix = ".debug" }
        release {
            signingConfig = signingConfigs.getByName(if (keyFile.exists()) "store" else "debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // One APK per processor type; the OCR engine is large and a phone needs only one copy.
    splits { abi { isEnable = true; reset(); include("arm64-v8a", "armeabi-v7a", "x86_64"); isUniversalApk = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // The logic tests also run on Android: its text matching (regex) engine is not the PC's.
    sourceSets.getByName("androidTest").java.srcDir("src/test/java")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    // Camera screen with edge detection. Runs inside Google Play services.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // Runs the bundled open-source PaddleOCR models (assets/ocr) on the phone.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
