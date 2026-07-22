plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.trindev.voicemonitor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.trindev.voicemonitor"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.5.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // Two ways to run the same UI/dispatcher:
    //   cloud    -> posts audio to the voice-api backend (small APK, ~10MB)
    //   onDevice -> fully offline whisper + Kotlin matcher, model bundled in
    //               assets (single self-contained APK, large; no network)
    flavorDimensions += "engine"
    productFlavors {
        create("cloud") {
            dimension = "engine"
        }
        create("onDevice") {
            dimension = "engine"
            applicationIdSuffix = ".ondevice" // installs side-by-side with cloud
            versionNameSuffix = "-ondevice"
            // Real tablets + Apple-silicon emulator are arm64-v8a; x86_64 covers
            // Intel emulators. Restricting ABIs keeps the (already large) APK down.
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }

    // ONNX model weights are already compressed; storing them uncompressed keeps
    // the APK the same size while letting the runtime read them faster.
    androidResources {
        noCompress += "onnx"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    // lifecycleScope for MainActivity's gesture-injection coroutines.
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.core:core-ktx:1.15.0")

    // On-device flavor only: sherpa-onnx (offline whisper). Vendored AAR
    // (not on Maven Central); fetch with scripts/fetch-ondevice-assets.sh.
    "onDeviceImplementation"(files("libs/sherpa-onnx-1.13.4.aar"))

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
