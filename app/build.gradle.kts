plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.stuartpal"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.stuartpal.minion"
        minSdk = 30
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
    }
    // One fixed signing key, so every build can be installed over the last one.
    signingConfigs {
        create("pal") {
            storeFile = file("stuartpal.keystore")
            storePassword = "stuartpal"
            keyAlias = "stuartpal"
            keyPassword = "stuartpal"
            enableV1Signing = true
            enableV2Signing = true
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("pal") }
        getByName("release") { signingConfig = signingConfigs.getByName("pal"); isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
