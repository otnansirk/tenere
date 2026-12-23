plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Dari tag Git saat rilis (v1.2.3 -> 1.2.3). Build lokal memakai nilai bawaan ini.
val appVersion = System.getenv("TENERE_VERSION") ?: "1.0.0"
val releaseKeystore: String? = System.getenv("TENERE_KEYSTORE")

android {
    namespace = "id.digitalsekuriti.tenere"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.digitalsekuriti.tenere"
        minSdk = 26
        targetSdk = 35
        // 1.2.3 -> 10203, jadi selalu naik bersama versinya.
        versionCode = appVersion.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }
        versionName = appVersion
        manifestPlaceholders["appLabel"] = "Tenere"
        // Build laptop memakai kunci lain, jadi dipasang sebagai aplikasi terpisah di samping versi rilis.
        if (releaseKeystore == null) {
            applicationIdSuffix = ".dev"
            manifestPlaceholders["appLabel"] = "Tenere Dev"
        }
    }

    signingConfigs {
        if (releaseKeystore != null) create("release") {
            storeFile = file(releaseKeystore)
            storePassword = System.getenv("TENERE_KEYSTORE_PASSWORD")
            keyAlias = "tenere"
            keyPassword = storePassword
        }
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
            // GitHub Actions memakai kunci rilis; build lokal tanpa kunci itu memakai kunci debug.
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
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
    // Pembaca teks huruf Latin, juga disertakan di APK.
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // UI scanner disediakan Google Play Services, jadi APK tetap kecil.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")

    // Peta tanpa API key; gambar peta dari OpenFreeMap (data OpenStreetMap).
    implementation("org.maplibre.gl:android-sdk:11.13.5")

    // Mode mock resmi untuk aplikasi yang membaca lokasi lewat Google Play Services.
    implementation("com.google.android.gms:play-services-location:21.3.0")

    testImplementation("junit:junit:4.13.2")
}
