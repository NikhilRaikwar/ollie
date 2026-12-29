plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The debug APK uses adb reverse. Release APKs point to the deployed API by default.
// Override either build with -PollieBackendUrl=https://your-test-backend.example
val backendUrlOverride = providers.gradleProperty("ollieBackendUrl").orNull?.trim()?.takeIf { it.isNotEmpty() }
val debugBackendUrl = backendUrlOverride ?: "http://127.0.0.1:8000"
val releaseBackendUrl = backendUrlOverride ?: "https://ollie-backend-7bou.onrender.com"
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
        testInstrumentationRunner = "ai.ollie.app.DeviceChecks"
        versionCode = 4
        versionName = "1.1.0"
        buildConfigField("boolean", "OLLIE_BACKEND_URL_OVERRIDDEN", (backendUrlOverride != null).toString())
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
        getByName("debug") {
            buildConfigField("String", "OLLIE_BACKEND_BASE_URL", "\"$debugBackendUrl\"")
        }
        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = false
            buildConfigField("String", "OLLIE_BACKEND_BASE_URL", "\"$releaseBackendUrl\"")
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
