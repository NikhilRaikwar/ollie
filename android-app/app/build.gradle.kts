plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Feature builds use adb reverse tcp:8000 tcp:8000. No production fallback.
val testBackendUrl = "http://127.0.0.1:8000"
val releaseKeystore = rootProject.file("app/ollie-release.jks")
val releaseStorePassword = providers.environmentVariable("OLLIE_KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("OLLIE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("OLLIE_KEY_PASSWORD").orNull
val releaseSigningAvailable = releaseKeystore.isFile && !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() && !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "ai.ollie.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ai.ollie.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.1.0"
        buildConfigField("String", "OLLIE_BACKEND_BASE_URL", "\"$testBackendUrl\"")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    signingConfigs {
        create("release") {
            if (releaseSigningAvailable) {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = false
            if (releaseSigningAvailable) signingConfig = signingConfigs.getByName("release")
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
