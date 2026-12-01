plugins {
    id("com.android.application")
}

// Sürüm bilgisi CI'dan -PversionCode / -PversionName ile gelir.
val viewerVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val viewerVersionName = (project.findProperty("versionName") as String?) ?: "0.1.0"

android {
    namespace = "com.ylc.anyphone.viewer"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ylc.anyphone.viewer"
        minSdk = 26
        targetSdk = 34
        versionCode = viewerVersionCode
        versionName = viewerVersionName
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("../app/keystore/debug.jks")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
