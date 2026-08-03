plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.droidharbor.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.droidharbor.android"
        minSdk = 26
        targetSdk = 34
        versionCode = 34
        versionName = "1.14.1"
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("DROIDHARBOR_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("DROIDHARBOR_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("DROIDHARBOR_KEY_ALIAS")
                keyPassword = System.getenv("DROIDHARBOR_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
