plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.minhtu.moneymanagement"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.minhtu.moneymanagement"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        ndk {
            abiFilters += "arm64-v8a"
        }

        // Default endpoints (can be overridden in SetupActivity -> EncryptedSharedPreferences)
        buildConfigField("String", "DEFAULT_API_BASE_URL", "\"https://money-management-web.vercel.app\"")
        buildConfigField("String", "DEFAULT_WEB_BASE_URL", "\"https://money-management-web.vercel.app\"")
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val ksPath = System.getenv("KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/*.kotlin_module"
        }
    }
}

dependencies {
    // Core AndroidX (lightweight XML Views, no Compose)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // WorkManager for offline-first retry
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // BiometricPrompt
    implementation("androidx.biometric:biometric:1.1.0")

    // EncryptedSharedPreferences (Android Keystore)
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // FusedLocationProviderClient for GPS coordinates
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Google Credential Manager (Native Google Sign-In)
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
}
