plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.sportai"
    compileSdk = 34

    defaultConfig {
        val backendUrl = providers.gradleProperty("SPORTS_BACKEND_URL").orElse("https://sport-ai.ilmiryak.workers.dev").get()
        applicationId = "com.example.sportai"
        minSdk = 24
        targetSdk = 34
        manifestPlaceholders["appLabel"] = "Sport AI"
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.0"
        buildConfigField("String", "SPORTS_BACKEND_URL", "\"$backendUrl\"")
    }

    if (System.getenv("LAB_SIGNING_READY") == "true") {
        signingConfigs.getByName("debug") {
            storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
            storeType = "PKCS12"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".labstable"
            versionNameSuffix = "-lab"
            manifestPlaceholders["appLabel"] = "Sport AI Lab+"
        }
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation(platform("androidx.compose:compose-bom:2024.02.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
