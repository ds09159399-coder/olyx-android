plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.olyx.assistant"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.olyx.assistant"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "6.0.0"
    }

    signingConfigs {
        create("release") {
            val ks = file("olyx-release.jks")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("OLYX_KS_PASS") ?: "olyxpass123"
                keyAlias = System.getenv("OLYX_KEY_ALIAS") ?: "olyx"
                keyPassword = System.getenv("OLYX_KEY_PASS") ?: "olyxpass123"
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = if (file("olyx-release.jks").exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 100% FREE, offline, zero-API-key wake-word engine
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("net.java.dev.jna:jna:5.14.0@aar")
}
