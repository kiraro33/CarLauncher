plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.carlauncher"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "app.carlauncher"
        minSdk = 28 // head units often report a newer Android than they run
        targetSdk = 33
        // raise both for every APK that goes to the car: Settings shows the number
        versionCode = 33
        versionName = "1.1.2"
        // x86_64 is only for the emulator, kept in so the tested APK is the shipped one
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Sideloaded on one car: the local debug key is enough. A store release needs its own key.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // old .so packing keeps the download small enough for a USB stick install
    packaging { jniLibs { useLegacyPackaging = true } }
    lint { disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi") } // not a Play Store app
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.maplibre.gl:android-sdk:12.3.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // the real parser: Android's is a stub in unit tests
}
