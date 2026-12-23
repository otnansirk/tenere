plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// From the Git tag on release (v1.2.3 -> 1.2.3). Local builds use this default.
val appVersion = System.getenv("TENERE_VERSION") ?: "1.0.0"
val releaseKeystore: String? = System.getenv("TENERE_KEYSTORE")

android {
    namespace = "id.digitalsekuriti.tenere"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.digitalsekuriti.tenere"
        minSdk = 26
        targetSdk = 35
        // 1.2.3 -> 10203, so it always goes up with the version.
        versionCode = appVersion.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }
        versionName = appVersion
        manifestPlaceholders["appLabel"] = "Tenere"
        // Laptop builds use a different key, so they install as a separate app next to the released one.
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
            // ARM phones only, to keep the APK small. Add x86_64 when using an emulator.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
        release {
            // Add "armeabi-v7a" to support old 32-bit phones.
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // GitHub Actions uses the release key; local builds without it use the debug key.
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }

    buildFeatures { compose = true }

    // Java 8: targets 9+ need jlink, which the JDK bundled with VS Code does not have.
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
    // The model ships in the APK, so scanning works offline without Google Play services.
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    // Latin text reader, also shipped in the APK.
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // The scanner UI comes from Google Play services, so the APK stays small.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")

    // Map without an API key; tiles from OpenFreeMap (OpenStreetMap data).
    implementation("org.maplibre.gl:android-sdk:11.13.5")

    // Official mock mode for apps that read location through Google Play services.
    implementation("com.google.android.gms:play-services-location:21.3.0")

    testImplementation("junit:junit:4.13.2")
}
