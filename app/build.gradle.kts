plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.pdfstudiolite"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.pdfstudiolite"
        minSdk = 23
        targetSdk = 35
        versionCode = 4
        versionName = "0.4-beta"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.core:core:1.13.1")
}
