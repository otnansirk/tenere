plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "id.digitalsekuriti.tenere"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.digitalsekuriti.tenere"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0"
    }

    buildTypes {
        debug {
            // Hanya HP ARM, supaya APK lebih kecil. Tambahkan x86_64 bila memakai emulator.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
        release {
            // Tambahkan "armeabi-v7a" kalau perlu mendukung HP lama 32-bit.
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Untuk pemakaian pribadi: kunci yang sama dengan versi debug, jadi data aplikasi tidak hilang.
            // Play Store membutuhkan kunci tersendiri.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }

    // Java 8: target 9+ butuh jlink, yang tidak ada di JDK bawaan VS Code.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions { jvmTarget = "1.8" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("androidx.camera:camera-mlkit-vision:1.4.1")
    // Model disertakan di APK, jadi scan bisa offline tanpa Google Play Services.
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    // UI scanner disediakan Google Play Services, jadi APK tetap kecil.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")

    // Peta tanpa API key; gambar peta dari OpenFreeMap (data OpenStreetMap).
    implementation("org.maplibre.gl:android-sdk:11.13.5")

    // Mode mock resmi untuk aplikasi yang membaca lokasi lewat Google Play Services.
    implementation("com.google.android.gms:play-services-location:21.3.0")

    testImplementation("junit:junit:4.13.2")
}
