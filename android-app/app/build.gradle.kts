plugins {
    id("com.android.application")
}

val configuredBackendUrl = providers.gradleProperty("ollieBackendBaseUrl")
    .orElse("http://10.0.2.2:8000")
    .get()

android {
    namespace = "ai.ollie.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "ai.ollie.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-day1"
        buildConfigField("String", "BACKEND_BASE_URL", "\"$configuredBackendUrl\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
